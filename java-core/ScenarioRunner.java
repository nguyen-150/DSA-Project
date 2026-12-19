import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Random;
public class ScenarioRunner {
    private static final double EPS = 1e-5;

    public static void main(String[] args) throws Exception {
        Path sharedDir = resolveSharedDir();
        Path scenariosDir = sharedDir.resolve("scenarios");
        Files.createDirectories(scenariosDir);

        BruteForcePicker oracle = new BruteForcePicker();

        runDynamicLifecycleCheck(oracle);
        runLargeFuzzCheck(oracle, 1000);

        exportScenarioAb(sharedDir, scenariosDir, oracle);
        exportScenarioOccludedCluster(scenariosDir, oracle);
        exportScenarioDynamicMove(scenariosDir, oracle);
        EdgeCaseRunner.exportAll(scenariosDir, oracle);   // edge_miss, edge_tie_break, edge_axis_parallel, edge_origin_inside
        List<AABB> maze = generateMaze(6, 6, 42L);
        exportMazeSweep(scenariosDir, oracle, maze, 1.0, 1.0, 16);
        LidarRunner.exportAll(scenariosDir, oracle);      // lidar_robot: robot lidar đi trong mê cung
        System.out.println("All scenarios and checks completed. Output dir: " + scenariosDir.toAbsolutePath());
    }

    private static Path resolveSharedDir() {
        Path fromCore = Path.of("../shared-data");
        if (Files.exists(fromCore.resolve("scenarios")) || Files.exists(fromCore)) {
            return fromCore;
        }
        return Path.of("shared-data");
    }

    private static void runDynamicLifecycleCheck(BruteForcePicker oracle) {
        Random rng = new Random(2026);
        List<AABB> initial = generateClusteredBoxes(80, rng);
        int threshold = 15;
        BVHPicker bvh = new BVHPicker(initial, threshold);

        Ray probeRay = new Ray(-20.0, 0.0, 0.0, 1.0, 0.0, 0.0);
        double tMax = 100.0;

        for (int step = 0; step < 45; step++) {
            int op = step % 3;
            if (op == 0) {
                String id = "dyn_box_" + step;
                double cx = (rng.nextDouble() - 0.5) * 24.0;
                double cy = (rng.nextDouble() - 0.5) * 10.0;
                double cz = (rng.nextDouble() - 0.5) * 10.0;
                bvh.addBox(new AABB(id, cx - 0.8, cy - 0.8, cz - 0.8, cx + 0.8, cy + 0.8, cz + 0.8));
            } else if (op == 1 && bvh.size() > 5) {
                int targetIdx = rng.nextInt(bvh.size());
                AABB target = bvh.getBoxes().get(targetIdx);
                double nx = (rng.nextDouble() - 0.5) * 24.0;
                double ny = (rng.nextDouble() - 0.5) * 10.0;
                double nz = (rng.nextDouble() - 0.5) * 10.0;
                double hx = 0.5 * (target.maxX - target.minX);
                double hy = 0.5 * (target.maxY - target.minY);
                double hz = 0.5 * (target.maxZ - target.minZ);
                bvh.moveBox(target.id, nx - hx, ny - hy, nz - hz, nx + hx, ny + hy, nz + hz);
            } else if (bvh.size() > 10) {
                int removeIdx = rng.nextInt(bvh.size());
                String removeId = bvh.getBoxes().get(removeIdx).id;
                bvh.removeBox(removeId);
            }

            PickingResult bvhRes = bvh.pick(probeRay, tMax, oracle);
            if (!bvhRes.oracleMatch) {
                throw new AssertionError("Dynamic mismatch at step " + step + ": hit=" + bvhRes.hitId + ", t=" + bvhRes.t);
            }
        }

        bvh.rebuild();
        PickingResult afterRebuild = bvh.pick(probeRay, tMax, oracle);
        if (!afterRebuild.oracleMatch) {
            throw new AssertionError("Post-rebuild mismatch");
        }
        System.out.println("Dynamic lifecycle check passed (refit + rebuild + oracleMatch=true).");
    }

    private static void runLargeFuzzCheck(BruteForcePicker oracle, int trials) {
        Random rng = new Random(1337);
        List<AABB> boxes = generateClusteredBoxes(150, rng);
        BVHPicker bvh = new BVHPicker(boxes, 25);

        int hits = 0;
        for (int i = 0; i < trials; i++) {
            double ox = (rng.nextDouble() - 0.5) * 30.0;
            double oy = (rng.nextDouble() - 0.5) * 20.0;
            double oz = (rng.nextDouble() - 0.5) * 20.0;

            double dx, dy, dz;
            switch (i % 6) {
                case 0 -> { dx = 1.0; dy = 0.0; dz = 0.0; }
                case 1 -> { dx = -1.0; dy = 0.0; dz = 0.0; }
                case 2 -> { dx = 0.0; dy = 1.0; dz = 0.0; }
                case 3 -> { dx = 0.0; dy = 0.0; dz = -1.0; }
                case 4 -> {
                    AABB sample = boxes.get(i % boxes.size());
                    ox = sample.centerX();
                    oy = sample.centerY();
                    oz = sample.centerZ();
                    dx = rng.nextDouble() - 0.5;
                    dy = rng.nextDouble() - 0.5;
                    dz = rng.nextDouble() - 0.5;
                }
                default -> {
                    dx = rng.nextDouble() - 0.5;
                    dy = rng.nextDouble() - 0.5;
                    dz = rng.nextDouble() - 0.5;
                }
            }

            Ray ray = new Ray(ox, oy, oz, dx, dy, dz);
            double tMax = 2.0 + rng.nextDouble() * 80.0;

            PickingResult bvhRes = bvh.pick(ray, tMax, null);
            PickingResult refRes = oracle.pick(boxes, ray, tMax);

            boolean sameId = (bvhRes.hitId == null && refRes.hitId == null)
                    || (bvhRes.hitId != null && bvhRes.hitId.equals(refRes.hitId));
            boolean sameT = (bvhRes.hitId == null && refRes.hitId == null)
                    || (Math.abs(bvhRes.t - refRes.t) <= EPS);

            if (!sameId || !sameT) {
                throw new AssertionError("Fuzz mismatch at trial " + i
                        + ": BVH=(" + bvhRes.hitId + ", " + bvhRes.t + ") vs Oracle=(" + refRes.hitId + ", " + refRes.t + ")");
            }
            if (bvhRes.hitId != null) {
                hits++;
            }
        }
        System.out.println("Large fuzz check passed: " + trials + "/" + trials + " rays (" + hits + " hits).");
    }

    private static void exportScenarioAb(Path sharedDir, Path scenariosDir, BruteForcePicker oracle) throws IOException {
        List<AABB> boxes = List.of(
                new AABB("box_A", 2.0, -1.0, -1.0, 3.0, 1.0, 1.0),
                new AABB("box_B", 5.0, -1.0, -1.0, 6.0, 1.0, 1.0),
                new AABB("box_C", -2.0, 2.0, -1.0, -1.0, 3.0, 1.0)
        );
        Ray ray = new Ray(0.0, 0.0, 0.0, 1.0, 0.0, 0.0);
        double tMax = 50.0;

        BVHPicker bvh = new BVHPicker(boxes, 10);
        PickingResult res = bvh.pick(ray, tMax, oracle);

        JsonIO.writeSceneState(sharedDir.resolve("scene_state.json"), "ab_t2_t5", boxes, ray, tMax);
        JsonIO.writeRayResult(sharedDir.resolve("ray_result.json"), res);

        JsonIO.writeStep(scenariosDir.resolve("ab_t2_t5/step_1"), "ab_t2_t5", boxes, ray, tMax, res);
    }

    private static void exportScenarioOccludedCluster(Path scenariosDir, BruteForcePicker oracle) throws IOException {
        Random rng = new Random(99);
        List<AABB> boxes = new ArrayList<>();
        boxes.add(new AABB("occluder_front", 3.0, -1.2, -1.2, 4.0, 1.2, 1.2));
        boxes.add(new AABB("target_back", 9.0, -1.0, -1.0, 10.5, 1.0, 1.0));
        boxes.addAll(generateClusteredBoxes(48, rng));

        Ray ray = new Ray(0.0, 0.0, 0.0, 1.0, 0.0, 0.0);
        double tMax = 60.0;

        BVHPicker bvh = new BVHPicker(boxes, 16);
        PickingResult res = bvh.pick(ray, tMax, oracle);

        JsonIO.writeStep(scenariosDir.resolve("occluded_cluster_50/step_1"), "occluded_cluster_50", boxes, ray, tMax, res);
    }

    private static void exportScenarioDynamicMove(Path scenariosDir, BruteForcePicker oracle) throws IOException {
        List<AABB> boxes = new ArrayList<>();
        boxes.add(new AABB("box_A", 2.0, -1.0, -1.0, 3.0, 1.0, 1.0));
        boxes.add(new AABB("box_B", 5.0, -1.0, -1.0, 6.0, 1.0, 1.0));
        boxes.add(new AABB("box_D", 8.0, -1.0, -1.0, 9.0, 1.0, 1.0));

        BVHPicker bvh = new BVHPicker(boxes, 16);
        Ray ray = new Ray(0.0, 0.0, 0.0, 1.0, 0.0, 0.0);
        double tMax = 50.0;

        PickingResult step1Res = bvh.pick(ray, tMax, oracle);
        JsonIO.writeStep(scenariosDir.resolve("dynamic_move_box_a/step_1"), "dynamic_move_box_a", bvh.getBoxes(), ray, tMax, step1Res);

        bvh.moveBox("box_A", 12.0, -1.0, -1.0, 13.0, 1.0, 1.0);
        PickingResult step2Res = bvh.pick(ray, tMax, oracle);
        JsonIO.writeStep(scenariosDir.resolve("dynamic_move_box_a/step_2"), "dynamic_move_box_a", bvh.getBoxes(), ray, tMax, step2Res);
    }

    private static List<AABB> generateClusteredBoxes(int count, Random rng) {
        List<AABB> list = new ArrayList<>(count);
        int clusters = Math.max(1, count / 10);
        double[][] centers = new double[clusters][3];
        for (int c = 0; c < clusters; c++) {
            centers[c][0] = (rng.nextDouble() - 0.5) * 28.0;
            centers[c][1] = (rng.nextDouble() - 0.5) * 14.0;
            centers[c][2] = (rng.nextDouble() - 0.5) * 14.0;
        }

        for (int i = 0; i < count; i++) {
            double[] c = centers[i % clusters];
            double cx = c[0] + (rng.nextDouble() - 0.5) * 3.0;
            double cy = c[1] + (rng.nextDouble() - 0.5) * 3.0;
            double cz = c[2] + (rng.nextDouble() - 0.5) * 3.0;
            double sx = 0.4 + rng.nextDouble() * 1.2;
            double sy = 0.4 + rng.nextDouble() * 1.2;
            double sz = 0.4 + rng.nextDouble() * 1.2;
            list.add(new AABB("box_" + i, cx - 0.5 * sx, cy - 0.5 * sy, cz - 0.5 * sz,
                    cx + 0.5 * sx, cy + 0.5 * sy, cz + 0.5 * sz));
        }
        return list;
    }

private static void exportMazeSweep(Path scenariosDir, BruteForcePicker oracle,
                                    List<AABB> walls, double cx, double cz, int rayCount) throws IOException {
    BVHPicker bvh = new BVHPicker(walls, 32);
    double tMax = 50.0;
    for (int i = 0; i < rayCount; i++) {
        double a = 2.0 * Math.PI * i / rayCount;
        Ray ray = new Ray(cx, 0.5, cz, Math.cos(a), 0.0, Math.sin(a));   // tia nằm ngang trên mặt phẳng X-Z
        PickingResult res = bvh.pick(ray, tMax, oracle);
        if (!res.oracleMatch) {
            throw new AssertionError("Maze sweep step " + (i + 1) + " does not match oracle");
        }
        JsonIO.writeStep(scenariosDir.resolve("maze_sweep/step_" + (i + 1)), "maze_sweep", walls, ray, tMax, res);
    }
}
/** Mê cung cols x rows ô, mỗi ô cạnh 2.0, tường dày 0.2, cao 1.0. Cùng seed -> cùng mê cung. */
static List<AABB> generateMaze(int cols, int rows, long seed) {
    final double cell = 2.0, th = 0.2, h = 1.0;
    Random rng = new Random(seed);
    boolean[][] seen = new boolean[cols][rows];
    boolean[][] openE = new boolean[cols][rows];   // thông giữa (c,r) và (c+1,r)
    boolean[][] openS = new boolean[cols][rows];   // thông giữa (c,r) và (c,r+1)

    Deque<int[]> stack = new ArrayDeque<>();
    stack.push(new int[]{0, 0});
    seen[0][0] = true;
    int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    while (!stack.isEmpty()) {
        int[] cur = stack.peek();
        List<int[]> next = new ArrayList<>();
        for (int[] d : dirs) {
            int nc = cur[0] + d[0], nr = cur[1] + d[1];
            if (nc >= 0 && nc < cols && nr >= 0 && nr < rows && !seen[nc][nr]) {
                next.add(new int[]{nc, nr, d[0], d[1]});
            }
        }
        if (next.isEmpty()) {
            stack.pop();
            continue;
        }
        int[] n = next.get(rng.nextInt(next.size()));
        if (n[2] == 1) openE[cur[0]][cur[1]] = true;
        if (n[2] == -1) openE[n[0]][n[1]] = true;
        if (n[3] == 1) openS[cur[0]][cur[1]] = true;
        if (n[3] == -1) openS[n[0]][n[1]] = true;
        seen[n[0]][n[1]] = true;
        stack.push(new int[]{n[0], n[1]});
    }

    List<AABB> walls = new ArrayList<>();
    int id = 0;
    // tường dọc (song song trục Z) tại x = c * cell, c = 0..cols
    for (int c = 0; c <= cols; c++) {
        for (int r = 0; r < rows; r++) {
            boolean border = (c == 0 || c == cols);
            if (border || !openE[c - 1][r]) {
                double x = c * cell;
                walls.add(new AABB(String.format("wall_%05d", id++),
                        x - th / 2, 0.0, r * cell - th / 2, x + th / 2, h, (r + 1) * cell + th / 2));
            }
        }
    }
    // tường ngang (song song trục X) tại z = r * cell, r = 0..rows
    for (int r = 0; r <= rows; r++) {
        for (int c = 0; c < cols; c++) {
            boolean border = (r == 0 || r == rows);
            if (border || !openS[c][r - 1]) {
                double z = r * cell;
                walls.add(new AABB(String.format("wall_%05d", id++),
                        c * cell - th / 2, 0.0, z - th / 2, (c + 1) * cell + th / 2, h, z + th / 2));
            }
        }
    }
    return walls;
}
}