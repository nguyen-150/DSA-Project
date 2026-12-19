import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * =====================================================================================
 *  ChallengeScenarioRunner - xuất dữ liệu "trước / sau khi sửa" để TRÌNH CHIẾU TRÊN GODOT
 * =====================================================================================
 *
 *  Ý TƯỞNG
 *  -------
 *  Viewer Godot chỉ đọc file JSON do Java ghi ra; nó không biết code Java là bản đúng hay bản lỗi.
 *  Vì vậy ta chỉ cần cho cả BẢN LỖI (BVHPicker_Bug1/2) và BẢN ĐÚNG (BVHPicker) ghi kết quả ra cùng
 *  định dạng, rồi gom thành scenario HAI BƯỚC:
 *        step_1 = kết quả của bản LỖI   (HUD hiện "Oracle Match: FALSE" màu đỏ)
 *        step_2 = kết quả của bản ĐÚNG  (HUD hiện "Oracle Match: TRUE"  màu xanh)
 *  Khi trình chiếu chỉ cần bấm "Next step" là thấy ngay "trước và sau" trên cùng một cảnh.
 *  Dữ liệu ở bước 1 là KẾT QUẢ THẬT của code lỗi, không phải số bịa.
 *
 *  HAI SCENARIO ĐƯỢC TẠO
 *  ---------------------
 *    challenge1_tie_break    : hai hộp hòa khoảng cách, bản lỗi trả về box_B, bản đúng trả về box_A.
 *    challenge2_parallel_axis: tia nằm đúng trên mặt hộp, bản lỗi báo TRƯỢT, bản đúng báo TRÚNG box_A.
 *  (Challenge 3-6 không hợp để vẽ bằng một tia: xem challenges/README.md.)
 *
 *  SAU KHI CHẠY, thêm hai dòng tên scenario vào mảng SCENARIOS trong
 *  godot-client/scripts/DemoController.gd:
 *        "challenge1_tie_break", "challenge2_parallel_axis"
 *
 *  Cách chạy (từ thư mục java-core, vì đường dẫn xuất là ../shared-data):
 *      javac -encoding UTF-8 -d out *.java challenges/*.java
 *      java -cp out ChallengeScenarioRunner
 */
public class ChallengeScenarioRunner {

    public static void main(String[] args) throws IOException {
        // Bước 1: tìm thư mục shared-data/scenarios (giống cách ScenarioRunner tìm).
        Path sharedDir = Files.exists(Path.of("../shared-data")) ? Path.of("../shared-data") : Path.of("shared-data");
        Path scenariosDir = sharedDir.resolve("scenarios");
        Files.createDirectories(scenariosDir);

        BruteForcePicker oracle = new BruteForcePicker();
        exportChallenge1(scenariosDir, oracle);
        exportChallenge2(scenariosDir, oracle);
        System.out.println("Challenge scenarios exported to: " + scenariosDir.toAbsolutePath());
        System.out.println("Add \"challenge1_tie_break\" and \"challenge2_parallel_axis\" to SCENARIOS in DemoController.gd.");
    }

    /** Scenario 1: hòa khoảng cách. Thứ tự (box_B, box_A) là thứ tự làm lộ lỗi. */
    private static void exportChallenge1(Path scenariosDir, BruteForcePicker oracle) throws IOException {
        List<AABB> boxes = List.of(
                new AABB("box_B", 2.0, -0.5, -0.5, 4.0, 0.5, 0.5),
                new AABB("box_A", 2.0, -1.0, -1.0, 3.0, 1.0, 1.0));
        Ray ray = new Ray(0.0, 0.0, 0.0, 1.0, 0.0, 0.0);
        double tMax = 50.0;

        // Bước 1: bản LỖI (đã bỏ tie-break).
        PickingResult bug = new BVHPicker_Bug1(boxes, 10).pick(ray, tMax, oracle);
        // Bước 2: bản ĐÚNG (BVHPicker thật).
        PickingResult fixed = new BVHPicker(boxes, 10).pick(ray, tMax, oracle);

        // Bước 3: kiểm tra lỗi có thật sự tái hiện, nếu không thì dừng (không xuất dữ liệu sai sự thật).
        if (bug.oracleMatch || !fixed.oracleMatch) {
            throw new AssertionError("challenge1: bug not reproduced or fix failed");
        }
        JsonIO.writeStep(scenariosDir.resolve("challenge1_tie_break/step_1"), "challenge1_tie_break", boxes, ray, tMax, bug);
        JsonIO.writeStep(scenariosDir.resolve("challenge1_tie_break/step_2"), "challenge1_tie_break", boxes, ray, tMax, fixed);
    }

    /** Scenario 2: tia nằm đúng trên mặt trên (y = 1) của box_A. Cảnh giống edge_axis_parallel. */
    private static void exportChallenge2(Path scenariosDir, BruteForcePicker oracle) throws IOException {
        List<AABB> boxes = List.of(
                new AABB("box_A", 2.0, -1.0, -1.0, 3.0, 1.0, 1.0),
                new AABB("box_B", 5.0, -1.0, -1.0, 6.0, 1.0, 1.0),
                new AABB("far_1", 0.0, 6.0, -1.0, 1.0, 7.0, 0.0),
                new AABB("far_2", 4.0, 6.0, 1.0, 5.0, 7.5, 2.0),
                new AABB("far_3", 8.0, -7.0, -1.0, 9.0, -6.0, 1.0));
        Ray ray = new Ray(0.0, 1.0, 0.0, 1.0, 0.0, 0.0);   // y = 1: đúng trên mặt trên của box_A
        double tMax = 50.0;

        PickingResult bug = new BVHPicker_Bug2(boxes, 10).pick(ray, tMax, oracle);
        PickingResult fixed = new BVHPicker(boxes, 10).pick(ray, tMax, oracle);

        if (bug.oracleMatch || !fixed.oracleMatch) {
            throw new AssertionError("challenge2: bug not reproduced or fix failed");
        }
        JsonIO.writeStep(scenariosDir.resolve("challenge2_parallel_axis/step_1"), "challenge2_parallel_axis", boxes, ray, tMax, bug);
        JsonIO.writeStep(scenariosDir.resolve("challenge2_parallel_axis/step_2"), "challenge2_parallel_axis", boxes, ray, tMax, fixed);
    }
}
