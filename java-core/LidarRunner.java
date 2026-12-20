import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Mô phỏng robot lidar đi trong mê cung và xuất chuỗi khung hình
 * shared-data/scenarios/lidar_robot/step_N/{scene_state.json, ray_result.json}.
 * Mỗi khung hình: (di chuyển vật cản) -> quét lidar 72 tia -> kiểm chứng oracle -> chọn hướng -> ghi step -> di chuyển.
 */
public class LidarRunner {
    static final String SCENE_ID = "lidar_robot";
    static final double RADIUS = 0.3;
    static final double GOAL_REACHED = 0.6;
    static final int MIN_FRAMES = 150;
    static final int MAX_FRAMES = 250;
    static final int HARD_LIMIT = 600;

    // vật cản động
    static final String OBSTACLE_ID = "obstacle_01";   // quy ước với Godot: id bắt đầu bằng "obstacle"
    static final int OBSTACLE_FRAME = 25;              // khung hình sớm nhất xuất hiện vật cản
    static final double OBSTACLE_HALF = 0.25;          // bề ngang 0.5 (hành lang rộng 1.8, robot 0.6)
    static final double OBSTACLE_HEIGHT = 0.8;
    static final double OBSTACLE_AMP = 0.6;            // trượt qua lại +-0.6 quanh tim hành lang
    static final int OBSTACLE_PERIOD = 40;             // khung hình cho một chu kỳ trượt

    static final int[] CANDIDATE_SIZES = {5, 4, 6};
    static final int MAX_SEED = 2000;

    public static final class Result {
        public final int cols, rows;
        public final long seed;
        public final int frames;
        public final boolean reached;
        public final boolean obstaclePlaced;
        /** Số lần robot quay đầu (>= 140 độ liên tiếp tại chỗ) trong một ô còn lối đi, tức hiểu nhầm là ngõ cụt. Mong muốn = 0. */
        public int falsePivotFrames = 0;
        Result(int cols, int rows, long seed, int frames, boolean reached, boolean obstaclePlaced) {
            this.cols = cols;
            this.rows = rows;
            this.seed = seed;
            this.frames = frames;
            this.reached = reached;
            this.obstaclePlaced = obstaclePlaced;
        }
    }

    /** Dò seed, rồi ghi cố định chuỗi khung hình của seed tìm được. */
    public static void exportAll(Path scenariosDir, BruteForcePicker oracle) throws IOException {
        runAxisParallelStress(oracle);

        Result best = null;
        for (int size : CANDIDATE_SIZES) {
            for (long seed = 1; seed <= MAX_SEED; seed++) {
                Result r = simulate(size, size, seed, null, oracle);
                if (r.reached && r.obstaclePlaced && r.falsePivotFrames == 0
                        && r.frames >= MIN_FRAMES && r.frames <= MAX_FRAMES) {
                    best = r;
                    break;
                }
            }
            if (best != null) break;
        }
        if (best == null) {
            throw new IllegalStateException("Không tìm được seed cho robot tới đích trong "
                    + MIN_FRAMES + ".." + MAX_FRAMES + " khung hình (thử kích thước " + java.util.Arrays.toString(CANDIDATE_SIZES) + ")");
        }

        Path outDir = scenariosDir.resolve(SCENE_ID);
        deleteRecursively(outDir);   // tránh sót step_N của lần chạy trước dài hơn
        Result done = simulate(best.cols, best.rows, best.seed, outDir, oracle);
        System.out.println("Lidar robot: maze " + done.cols + "x" + done.rows + ", seed " + done.seed
                + ", " + done.frames + " frames, reached goal=" + done.reached
                + ", false dead-end U-turns=" + done.falsePivotFrames
                + ". Output: " + outDir.toAbsolutePath());
    }

    // ------------------------------------------------------------------ mô phỏng

    static Result simulate(int cols, int rows, long seed, Path outDir, BruteForcePicker oracle) throws IOException {
        List<AABB> walls = ScenarioRunner.generateMaze(cols, rows, seed);
        BVHPicker bvh = new BVHPicker(walls, 1000);   // ngưỡng rebuild cao: refit là chủ đạo
        RobotNavigator nav = new RobotNavigator();

        Robot robot = new Robot(1.0, LidarScanner.RAY_Y, 1.0, 0.0, RADIUS);
        double[] goal = {2.0 * cols - 1.0, LidarScanner.RAY_Y, 2.0 * rows - 1.0};
        double tMax = LidarScanner.T_MAX;

        boolean placed = false;
        int placedFrame = 0;
        double obsAxisCenter = 0, obsCrossCenter = 0;
        boolean slideAlongZ = true;
        boolean everPlaced = false;

        boolean reached = false;
        int falsePivots = 0;
        double pivotAccum = 0.0;      // tổng góc xoay của chuỗi khung hình đứng yên liên tiếp
        boolean pivotCounted = false;
        int frame = 1;
        for (; frame <= HARD_LIMIT; frame++) {
            // --- vật cản động
            if (!placed && frame >= OBSTACLE_FRAME) {
                double[] spot = findObstacleSpot(robot, bvh.getBoxes());
                if (spot != null) {
                    obsAxisCenter = spot[0];
                    obsCrossCenter = spot[1];
                    slideAlongZ = spot[2] > 0.5;   // true: trượt theo Z (hành lang dọc theo X)
                    bvh.addBox(obstacleBox(obsAxisCenter, obsCrossCenter, 0.0, slideAlongZ));   // addBox TRƯỚC moveBox
                    placed = true;
                    everPlaced = true;
                    placedFrame = frame;
                }
            } else if (placed) {
                double off = OBSTACLE_AMP * Math.sin(2.0 * Math.PI * (frame - placedFrame) / OBSTACLE_PERIOD);
                AABB next = obstacleBox(obsAxisCenter, obsCrossCenter, off, slideAlongZ);
                if (!circleHitsBox(robot.x, robot.z, robot.radius, next)) {   // không trượt đè lên robot
                    bvh.moveBox(OBSTACLE_ID, next.minX, next.minY, next.minZ, next.maxX, next.maxY, next.maxZ);
                }
            }

            // --- quét + kiểm chứng
            LidarScan scan = LidarScanner.scan(bvh, robot.x, robot.z, robot.headingDeg, tMax, oracle);
            if (!scan.oracleMatch) {
                throw new AssertionError("Lidar mismatch at frame " + frame + " (seed " + seed + "): "
                        + scan.mismatchCount + " rays differ, first: " + scan.firstMismatch);
            }
            List<AABB> boxes = bvh.getBoxes();
            if (collides(robot.x, robot.z, robot.radius, boxes)) {
                throw new AssertionError("Robot penetrates a wall at frame " + frame + " (seed " + seed + ")");
            }

            // --- quyết định
            RobotNavigator.Decision dec = nav.decide(scan.dist, robot.radius);
            double newHeading = Robot.normalizeDeg(robot.headingDeg + dec.turnDeg);

            if (outDir != null) {
                JsonIO.writeLidarStep(outDir.resolve("step_" + frame), SCENE_ID, boxes, robot, goal, tMax,
                        scan, newHeading, dec.minFront);
            }

            double gd = Math.hypot(goal[0] - robot.x, goal[2] - robot.z);
            if (gd < GOAL_REACHED) {
                reached = true;
                break;
            }

            // --- thống kê: chuỗi xoay tại chỗ tổng >= 140 độ trong ô có >= 2 lối ra (vật cản không ở gần)
            if (!dec.move) {
                pivotAccum += Math.abs(dec.turnDeg);
                boolean obstacleNear = placed && distToObstacle(robot, boxes) < 1.5;
                int c = (int) Math.floor(robot.x / 2.0), r = (int) Math.floor(robot.z / 2.0);
                if (!pivotCounted && pivotAccum >= 140.0 && !obstacleNear
                        && c >= 0 && c < cols && r >= 0 && r < rows
                        && exitCount(boxes, cols, rows, c, r) >= 2) {
                    falsePivots++;
                    pivotCounted = true;
                }
            } else {
                pivotAccum = 0.0;
                pivotCounted = false;
            }

            // --- di chuyển
            robot.headingDeg = newHeading;
            if (dec.move) {
                double a = Math.toRadians(newHeading);
                double nx = robot.x + RobotNavigator.STEP * Math.cos(a);
                double nz = robot.z + RobotNavigator.STEP * Math.sin(a);
                if (!collides(nx, nz, robot.radius, boxes)) {
                    robot.x = nx;
                    robot.z = nz;
                }
            }
        }
        int frames = Math.min(frame, HARD_LIMIT);
        Result res = new Result(cols, rows, seed, frames, reached, everPlaced);
        res.falsePivotFrames = falsePivots;
        return res;
    }

    private static double distToObstacle(Robot r, List<AABB> boxes) {
        for (AABB b : boxes) {
            if (b.id.equals(OBSTACLE_ID)) {
                double dx = Math.max(Math.max(b.minX - r.x, 0.0), r.x - b.maxX);
                double dz = Math.max(Math.max(b.minZ - r.z, 0.0), r.z - b.maxZ);
                return Math.hypot(dx, dz);
            }
        }
        return Double.POSITIVE_INFINITY;
    }

    /** Số lối ra của ô (c, r), suy từ các tường mê cung (bỏ qua vật cản). */
    static int exitCount(List<AABB> boxes, int cols, int rows, int c, int r) {
        int n = 0;
        if (c < cols - 1 && !wallAt(boxes, true, (c + 1) * 2.0, r * 2.0 + 1.0)) n++;
        if (c > 0 && !wallAt(boxes, true, c * 2.0, r * 2.0 + 1.0)) n++;
        if (r < rows - 1 && !wallAt(boxes, false, (r + 1) * 2.0, c * 2.0 + 1.0)) n++;
        if (r > 0 && !wallAt(boxes, false, r * 2.0, c * 2.0 + 1.0)) n++;
        return n;
    }

    /** Có tường dọc (vertical = true, tại x = line, phủ z = mid) hoặc tường ngang (tại z = line, phủ x = mid) không. */
    private static boolean wallAt(List<AABB> boxes, boolean vertical, double line, double mid) {
        for (AABB b : boxes) {
            if (!b.id.startsWith("wall")) continue;
            if (vertical) {
                if (Math.abs(0.5 * (b.minX + b.maxX) - line) < 0.01 && b.minZ <= mid && mid <= b.maxZ) return true;
            } else {
                if (Math.abs(0.5 * (b.minZ + b.maxZ) - line) < 0.01 && b.minX <= mid && mid <= b.maxX) return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ vật cản

    private static AABB obstacleBox(double axisCenter, double crossCenter, double offset, boolean slideAlongZ) {
        double cx, cz;
        if (slideAlongZ) { cx = axisCenter; cz = crossCenter + offset; }
        else             { cz = axisCenter; cx = crossCenter + offset; }
        return new AABB(OBSTACLE_ID, cx - OBSTACLE_HALF, 0.0, cz - OBSTACLE_HALF,
                cx + OBSTACLE_HALF, OBSTACLE_HEIGHT, cz + OBSTACLE_HALF);
    }

    /**
     * Tìm chỗ đặt vật cản trong hành lang thẳng phía trước robot.
     * Trả {tọa độ dọc hành lang, tâm ngang hành lang, 1 nếu trượt theo Z / 0 nếu theo X} hoặc null.
     */
    private static double[] findObstacleSpot(Robot r, List<AABB> boxes) {
        double a = Math.toRadians(r.headingDeg);
        double c = Math.cos(a), s = Math.sin(a);
        boolean alongX = Math.abs(c) >= Math.abs(s);
        if (Math.max(Math.abs(c), Math.abs(s)) < 0.97) return null;   // robot đang xoay, chưa thẳng hành lang
        double sign = alongX ? Math.signum(c) : Math.signum(s);
        double pos = alongX ? r.x : r.z;
        double cross = alongX ? r.z : r.x;
        double crossCenter = Math.floor(cross / 2.0) * 2.0 + 1.0;

        for (double ahead : new double[]{3.0, 2.5, 2.0}) {
            double axisCenter = pos + sign * ahead;
            boolean ok = true;
            for (double off : new double[]{-OBSTACLE_AMP, 0.0, OBSTACLE_AMP}) {
                AABB cand = obstacleBox(axisCenter, crossCenter, off, alongX);
                for (AABB w : boxes) {
                    if (overlapXZ(cand, w, 0.05)) { ok = false; break; }
                }
                if (!ok) break;
            }
            if (ok) return new double[]{axisCenter, crossCenter, alongX ? 1.0 : 0.0};
        }
        return null;
    }

    private static boolean overlapXZ(AABB a, AABB b, double margin) {
        return a.minX < b.maxX + margin && a.maxX > b.minX - margin
                && a.minZ < b.maxZ + margin && a.maxZ > b.minZ - margin;
    }

    // ------------------------------------------------------------------ va chạm

    static boolean circleHitsBox(double x, double z, double r, AABB b) {
        double dx = Math.max(Math.max(b.minX - x, 0.0), x - b.maxX);
        double dz = Math.max(Math.max(b.minZ - z, 0.0), z - b.maxZ);
        return dx * dx + dz * dz < r * r;
    }

    static boolean collides(double x, double z, double r, List<AABB> boxes) {
        for (AABB b : boxes) {
            if (circleHitsBox(x, z, r, b)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ J5: ca nhạy cảm

    /**
     * Quét sát tường với heading song song trục (các tia 0/90/180/270 độ có thành phần đúng bằng 0)
     * và heading lệch, so với oracle. Lệch thì ném AssertionError.
     */
    static void runAxisParallelStress(BruteForcePicker oracle) {
        List<AABB> walls = ScenarioRunner.generateMaze(6, 6, 42L);
        BVHPicker bvh = new BVHPicker(walls, 1000);
        int checked = 0;
        double[] headings = {0.0, 90.0, 180.0, 270.0, 37.0};
        double[] offsets = {0.3, 0.31, 0.9, 1.0, 1.7, 1.9};   // sát tường tới giữa ô
        for (double h : headings) {
            for (int cx = 0; cx < 6; cx++) {
                for (int cz = 0; cz < 6; cz++) {
                    for (double ox : offsets) {
                        double px = cx * 2.0 + ox;
                        double pz = cz * 2.0 + 1.0;
                        LidarScan s = LidarScanner.scan(bvh, px, pz, h, LidarScanner.T_MAX, oracle);
                        if (!s.oracleMatch) {
                            throw new AssertionError("Axis-parallel stress mismatch at heading " + h
                                    + ", pos (" + px + "," + pz + "): " + s.firstMismatch);
                        }
                        checked++;
                    }
                }
            }
        }
        System.out.println("Lidar axis-parallel stress passed: " + checked + " scans x 72 rays match oracle.");
    }

    // ------------------------------------------------------------------ tiện ích

    private static void deleteRecursively(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.delete(p);
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });
        }
    }
}
