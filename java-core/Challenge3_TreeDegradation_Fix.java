/**
 * =====================================================================================
 *  CHALLENGE 3 (BẢN ĐÃ SỬA): refit kèm cơ chế "dựng lại khi hộp bao phình quá to"
 * =====================================================================================
 *
 *  CÁCH ĐÃ SỬA (nằm trong code thật BVHPicker.java):
 *    - Mỗi Node lưu builtArea = diện tích hộp bao lúc dựng cây.
 *    - refitUpward() sau mỗi lần cập nhật so sánh diện tích hiện tại với builtArea; nếu lớn hơn
 *      inflationLimit lần thì đặt cờ inflationRebuildNeeded = true.
 *    - moveBox()/addBox()/removeBox() thấy cờ này thì gọi rebuild().
 *    - addBox() cũng đặt cờ nếu một lá chứa quá 16 hộp (LEAF_OVERFLOW_LIMIT).
 *
 *  Đây là chế độ "lai" (hybrid): refit cho rẻ, chỉ dựng lại khi thật sự cần.
 *
 *  FILE NÀY LÀM GÌ?
 *  ----------------
 *  Chạy CHÍNH XÁC thí nghiệm của file Bug (cùng cảnh, cùng 2000 lần di chuyển, cùng tia),
 *  chỉ đổi inflationLimit từ vô cực thành 2.0.
 *
 *  Cách chạy (từ thư mục java-core):
 *      javac -encoding UTF-8 -d out *.java challenges/*.java
 *      java -cp out Challenge3_TreeDegradation_Fix
 */
public class Challenge3_TreeDegradation_Fix {

    public static void main(String[] args) {
        ChallengeUtil.banner("CHALLENGE 3 (FIX): refit + rebuild when a parent box inflates beyond 2x");

        // Hai thí nghiệm giống hệt file Bug (di chuyển xa, rồi di chuyển nhẹ), chỉ đổi ngưỡng thành 2.0.
        ChallengeUtil.runDegradationExperiment("[HYBRID, large moves: inflationLimit = 2.0]", 2.0, 15.0);
        System.out.println();
        ChallengeUtil.runDegradationExperiment("[HYBRID, small moves: inflationLimit = 2.0]", 2.0, 0.75);

        System.out.println();
        System.out.println("Read the numbers: 'after' should now be close to 'fresh rebuild' (the best possible tree).");
        System.out.println("Large moves: the protection fires very often (see 'rebuilds'), which keeps queries fast but costs build time.");
        System.out.println("Small moves: the tree barely degrades, the protection never fires and plain refit is already enough.");
        System.out.println("So the hybrid pays for rebuilds only when the scene really changed a lot.");
    }
}
