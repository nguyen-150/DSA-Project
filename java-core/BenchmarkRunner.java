import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

public class BenchmarkRunner {
    private static final int[] SCENE_SIZES = {1000, 10000, 50000, 100000};
    private static final int WARMUP_QUERIES = 150;
    private static final int MEASURED_QUERIES = 500;

    public static void main(String[] args) throws Exception {
        Path csvPath = resolveCsvPath();
        BruteForcePicker oracle = new BruteForcePicker();

        StringBuilder csv = new StringBuilder();
        csv.append("box_count,algorithm,queries,avg_ms,p95_ms,avg_tested_nodes,avg_tested_primitives,avg_culled_boxes,oracle_match_rate\n");

        System.out.printf(Locale.US, "%-10s | %-18s | %-10s | %-10s | %-10s | %-10s%n",
                "Boxes", "Algorithm", "Avg (ms)", "P95 (ms)", "Avg Prims", "Avg Culled");
        System.out.println("---------------------------------------------------------------------------------");

        for (int n : SCENE_SIZES) {
            List<AABB> boxes = generateScene(n, 2026L + n);
            Ray[] warmupRays = generateRays(WARMUP_QUERIES, boxes, 7000L + n);
            Ray[] testRays = generateRays(MEASURED_QUERIES, boxes, 9000L + n);
            double tMax = 120.0;

            BVHPicker bvh = new BVHPicker(boxes, 32);

            for (Ray r : warmupRays) {
                oracle.pick(boxes, r, tMax);
                bvh.pick(r, tMax, null);
            }

            double[] oracleTimesMs = new double[MEASURED_QUERIES];
            long oraclePrimsTotal = 0;
            for (int i = 0; i < MEASURED_QUERIES; i++) {
                long t0 = System.nanoTime();
                PickingResult r = oracle.pick(boxes, testRays[i], tMax);
                long dt = System.nanoTime() - t0;
                oracleTimesMs[i] = dt / 1_000_000.0;
                oraclePrimsTotal += r.testedPrimitives;
            }
            appendRow(csv, n, "BruteForceOracle", MEASURED_QUERIES, oracleTimesMs,
                    0.0, (double) oraclePrimsTotal / MEASURED_QUERIES, 0.0, 1.0);
            printRow(n, "BruteForceOracle", oracleTimesMs, (double) oraclePrimsTotal / MEASURED_QUERIES, 0.0);

            double[] bvhTimesMs = new double[MEASURED_QUERIES];
            long bvhNodesTotal = 0;
            long bvhPrimsTotal = 0;
            long bvhCulledTotal = 0;
            int matches = 0;

            for (int i = 0; i < MEASURED_QUERIES; i++) {
                long t0 = System.nanoTime();
                PickingResult r = bvh.pick(testRays[i], tMax, null);
                long dt = System.nanoTime() - t0;
                bvhTimesMs[i] = dt / 1_000_000.0;
                bvhNodesTotal += r.testedNodes;
                bvhPrimsTotal += r.testedPrimitives;
                bvhCulledTotal += r.culledBoxes;

                PickingResult ref = oracle.pick(boxes, testRays[i], tMax);
                boolean sameId = (r.hitId == null && ref.hitId == null)
                        || (r.hitId != null && r.hitId.equals(ref.hitId));
                boolean sameT = (r.hitId == null && ref.hitId == null)
                        || (Math.abs(r.t - ref.t) <= 1e-5);
                if (sameId && sameT) {
                    matches++;
                }
            }

            double avgNodes = (double) bvhNodesTotal / MEASURED_QUERIES;
            double avgPrims = (double) bvhPrimsTotal / MEASURED_QUERIES;
            double avgCulled = (double) bvhCulledTotal / MEASURED_QUERIES;
            double matchRate = (double) matches / MEASURED_QUERIES;

            appendRow(csv, n, "BVH_FrontToBack", MEASURED_QUERIES, bvhTimesMs,
                    avgNodes, avgPrims, avgCulled, matchRate);
            printRow(n, "BVH_FrontToBack", bvhTimesMs, avgPrims, avgCulled);
        }

        Files.createDirectories(csvPath.getParent());
        Files.writeString(csvPath, csv.toString(), StandardCharsets.UTF_8);
        System.out.println("\nSaved CSV report to: " + csvPath.toAbsolutePath());
    }

    private static Path resolveCsvPath() {
        Path fromCore = Path.of("../benchmark-results/bvh_vs_oracle.csv");
        if (Files.exists(Path.of("../benchmark-results"))) {
            return fromCore;
        }
        return Path.of("benchmark-results/bvh_vs_oracle.csv");
    }

    private static List<AABB> generateScene(int count, long seed) {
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

    private static Ray[] generateRays(int count, List<AABB> boxes, long seed) {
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

            double dx = tx - ox;
            double dy = ty - oy;
            double dz = tz - oz;
            if (dx == 0.0 && dy == 0.0 && dz == 0.0) {
                dx = 1.0;
            }
            rays[i] = new Ray(ox, oy, oz, dx, dy, dz);
        }
        return rays;
    }

    private static double percentile(double[] values, double p) {
        double[] sorted = Arrays.copyOf(values, values.length);
        Arrays.sort(sorted);
        int idx = (int) Math.ceil(p * sorted.length) - 1;
        if (idx < 0) idx = 0;
        if (idx >= sorted.length) idx = sorted.length - 1;
        return sorted[idx];
    }

    private static double average(double[] values) {
        double sum = 0.0;
        for (double v : values) {
            sum += v;
        }
        return sum / values.length;
    }

    private static void appendRow(StringBuilder csv, int boxCount, String algo, int queries,
                                  double[] timesMs, double avgNodes, double avgPrims,
                                  double avgCulled, double matchRate) throws IOException {
        csv.append(String.format(Locale.US, "%d,%s,%d,%.6f,%.6f,%.2f,%.2f,%.2f,%.4f%n",
                boxCount, algo, queries, average(timesMs), percentile(timesMs, 0.95),
                avgNodes, avgPrims, avgCulled, matchRate));
    }

    private static void printRow(int boxCount, String algo, double[] timesMs,
                                 double avgPrims, double avgCulled) {
        System.out.printf(Locale.US, "%-10d | %-18s | %-10.4f | %-10.4f | %-10.1f | %-10.1f%n",
                boxCount, algo, average(timesMs), percentile(timesMs, 0.95), avgPrims, avgCulled);
    }
}