import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Xuất các kịch bản ca biên cho Godot (mỗi kịch bản là thư mục step_N chứa scene_state.json + ray_result.json):
 *   edge_miss, edge_tie_break, edge_axis_parallel, edge_origin_inside.
 *
 * Chạy riêng:  java -cp out EdgeCaseRunner
 * Cũng được ScenarioRunner gọi tự động.
 */
public class EdgeCaseRunner {
    public static void main(String[] args) throws Exception {
        Path shared = Files.exists(Path.of("../shared-data")) ? Path.of("../shared-data") : Path.of("shared-data");
        Path scenariosDir = shared.resolve("scenarios");
        Files.createDirectories(scenariosDir);
        exportAll(scenariosDir, new BruteForcePicker());
        System.out.println("Edge-case scenarios exported to: " + scenariosDir.toAbsolutePath());
    }

    public static void exportAll(Path scenariosDir, BruteForcePicker oracle) throws IOException {
        exportMiss(scenariosDir, oracle);
        exportTieBreak(scenariosDir, oracle);
        exportAxisParallel(scenariosDir, oracle);
        exportOriginInside(scenariosDir, oracle);
    }

    /** Vài hộp ở xa trục tia để cây BVH có nút trong và có hộp bị bỏ qua (culled). */
    private static List<AABB> withDistractors(List<AABB> main) {
        List<AABB> all = new ArrayList<>(main);
        all.add(new AABB("far_1", 0.0, 6.0, -1.0, 1.0, 7.0, 0.0));
        all.add(new AABB("far_2", 4.0, 6.0, 1.0, 5.0, 7.5, 2.0));
        all.add(new AABB("far_3", 8.0, -7.0, -1.0, 9.0, -6.0, 1.0));
        return all;
    }

    private static void step(Path scenariosDir, BruteForcePicker oracle, String name, int stepNo,
                             List<AABB> boxes, Ray ray, double tMax) throws IOException {
        BVHPicker bvh = new BVHPicker(boxes, 10);
        PickingResult res = bvh.pick(ray, tMax, oracle);
        if (!res.oracleMatch) {
            throw new AssertionError("Edge scenario " + name + " step_" + stepNo + " does not match oracle");
        }
        JsonIO.writeStep(scenariosDir.resolve(name + "/step_" + stepNo), name, boxes, ray, tMax, res);
    }

    // Trượt: tia hướng ra xa mọi hộp -> hit_id = null, t = null
    private static void exportMiss(Path dir, BruteForcePicker oracle) throws IOException {
        List<AABB> boxes = withDistractors(List.of(
                new AABB("box_A", 2.0, -1.0, -1.0, 3.0, 1.0, 1.0),
                new AABB("box_B", 5.0, -1.0, -1.0, 6.0, 1.0, 1.0)));
        step(dir, oracle, "edge_miss", 1, boxes, new Ray(0.0, 0.0, 0.0, -1.0, 0.0, 0.0), 50.0);
    }

    // Hòa: box_A và box_B cùng mặt trước x=2 -> t=2 cho cả hai, chọn id nhỏ hơn (box_A)
    private static void exportTieBreak(Path dir, BruteForcePicker oracle) throws IOException {
        List<AABB> boxes = withDistractors(List.of(
                new AABB("box_B", 2.0, -0.5, -0.5, 4.0, 0.5, 0.5),
                new AABB("box_A", 2.0, -1.0, -1.0, 3.0, 1.0, 1.0),
                new AABB("box_C", 6.0, -1.0, -1.0, 7.0, 1.0, 1.0)));
        step(dir, oracle, "edge_tie_break", 1, boxes, new Ray(0.0, 0.0, 0.0, 1.0, 0.0, 0.0), 50.0);
    }

    // Song song trục: step_1 tia ngoài slab Y (trượt); step_2 tia nằm đúng trên mặt trên y=1 (trúng, t=2)
    private static void exportAxisParallel(Path dir, BruteForcePicker oracle) throws IOException {
        List<AABB> boxes = withDistractors(List.of(
                new AABB("box_A", 2.0, -1.0, -1.0, 3.0, 1.0, 1.0),
                new AABB("box_B", 5.0, -1.0, -1.0, 6.0, 1.0, 1.0)));
        step(dir, oracle, "edge_axis_parallel", 1, boxes, new Ray(0.0, 1.5, 0.0, 1.0, 0.0, 0.0), 50.0);
        step(dir, oracle, "edge_axis_parallel", 2, boxes, new Ray(0.0, 1.0, 0.0, 1.0, 0.0, 0.0), 50.0);
    }

    // Gốc tia trong hộp: step_1 gốc ở tâm box_A (t=0); step_2 gốc nằm trên mặt box_A (t=0)
    private static void exportOriginInside(Path dir, BruteForcePicker oracle) throws IOException {
        List<AABB> boxes = withDistractors(List.of(
                new AABB("box_A", -1.0, -1.0, -1.0, 1.0, 1.0, 1.0),
                new AABB("box_B", 3.0, -1.0, -1.0, 4.0, 1.0, 1.0)));
        step(dir, oracle, "edge_origin_inside", 1, boxes, new Ray(0.0, 0.0, 0.0, 1.0, 0.0, 0.0), 50.0);
        step(dir, oracle, "edge_origin_inside", 2, boxes, new Ray(1.0, 0.0, 0.0, 1.0, 0.0, 0.0), 50.0);
    }
}
