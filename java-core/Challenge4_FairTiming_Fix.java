import java.util.List;

/**
 * =====================================================================================
 *  CHALLENGE 4 (BẢN ĐÃ SỬA): đo thời gian công bằng bằng các hàm "Fast"
 * =====================================================================================
 *
 *  CÁCH ĐÃ SỬA (nằm trong code thật của dự án):
 *    - BVHPicker.pickFast(ray, tMax)            : chỉ ĐẾM, không ghi sổ, không quét N hộp.
 *    - BruteForcePicker.pickFast(boxes, ray, tMax) : vét cạn "sạch", cũng không ghi sổ.
 *    - Các hàm pick() (có ghi sổ) chỉ dùng để VẼ HÌNH (xuất JSON cho Godot), không bao giờ dùng để đo giờ.
 *    - Hai hàm Fast cho kết quả (hitId, t) GIỐNG HỆT hàm pick() tương ứng; chỉ khác là không tốn công ghi sổ.
 *    - BenchmarkRunner đo bằng các hàm Fast, và mọi câu trả lời của BVH vẫn được so với oracle
 *      NGOÀI vùng tính giờ.
 *
 *  FILE NÀY LÀM GÌ?
 *  ----------------
 *  Chạy cùng cảnh, cùng tia như file Bug, nhưng đo BVH bằng pickFast(). Đồng thời kiểm tra
 *  rằng đáp án của pickFast() vẫn khớp oracle, để chắc rằng "nhanh hơn" không phải do "làm sai".
 *
 *  CHÚ Ý: con số thời gian phụ thuộc vào máy bạn chạy. Hãy nhìn TỈ LỆ (speed-up), không nhìn số tuyệt đối.
 *
 *  Cách chạy (từ thư mục java-core):
 *      javac -encoding UTF-8 -d out *.java challenges/*.java
 *      java -cp out Challenge4_FairTiming_Fix
 */
public class Challenge4_FairTiming_Fix {

    public static void main(String[] args) {
        ChallengeUtil.banner("CHALLENGE 4 (FIX): timing BVH.pickFast() against a clean brute force");

        final int warmUp = 150;
        final int measured = 300;
        final double tMax = 120.0;
        BruteForcePicker oracle = new BruteForcePicker();

        System.out.printf("%-10s | %-22s | %-24s | %-8s | %-14s%n",
                "boxes", "brute force clean (ms)", "BVH pickFast() (ms)", "speed-up", "oracle matches");
        System.out.println("---------------------------------------------------------------------------------------");

        for (int n : new int[]{1000, 10000, 100000}) {
            List<AABB> boxes = ChallengeUtil.clusteredScene(n, 2026L + n);
            Ray[] warmRays = ChallengeUtil.clusteredRays(warmUp, boxes, 7000L + n);
            Ray[] rays = ChallengeUtil.clusteredRays(measured, boxes, 9000L + n);
            BVHPicker bvh = new BVHPicker(boxes, 32);

            // Khởi động (không tính giờ).
            for (Ray r : warmRays) {
                oracle.pickFast(boxes, r, tMax);
                bvh.pickFast(r, tMax);
            }

            // Đo vét cạn sạch.
            double bruteMs = 0;
            for (Ray r : rays) {
                long t0 = System.nanoTime();
                oracle.pickFast(boxes, r, tMax);
                bruteMs += (System.nanoTime() - t0) / 1_000_000.0;
            }
            bruteMs /= measured;

            // Đo BVH bằng pickFast()  <-- ĐÃ SỬA: không ghi sổ, không quét N hộp.
            double bvhMs = 0;
            for (Ray r : rays) {
                long t0 = System.nanoTime();
                bvh.pickFast(r, tMax);
                bvhMs += (System.nanoTime() - t0) / 1_000_000.0;
            }
            bvhMs /= measured;

            // Kiểm tra đáp án NGOÀI vùng tính giờ: pickFast phải khớp oracle trên mọi tia.
            int matches = 0;
            for (Ray r : rays) {
                if (ChallengeUtil.sameHit(bvh.pickFast(r, tMax), oracle.pick(boxes, r, tMax))) {
                    matches++;
                }
            }

            System.out.printf("%-10d | %-22.4f | %-24.4f | %-8s | %d / %d%n",
                    n, bruteMs, bvhMs, String.format("%.1fx", bruteMs / bvhMs), matches, measured);
        }

        System.out.println();
        System.out.println("Read the table: now the speed-up grows with N, as the theory predicts (BVH ~ O(log N), brute force O(N)).");
    }
}
