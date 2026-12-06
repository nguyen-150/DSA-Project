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
    private static final int DYNAMIC_OPS = 200;

    public static void main(String[] args) throws Exception {
        Path resultsDir = resolveResultsDir();
        Files.createDirectories(resultsDir);

        BruteForcePicker oracle = new BruteForcePicker();
        runStaticQueryBenchmark(resultsDir.resolve("bvh_vs_oracle.csv"), oracle);
        runDynamicUpdateBenchmark(resultsDir.resolve("dynamic_refit_vs_rebuild.csv"), oracle);
    }

    private static void runStaticQueryBenchmark(Path csvPath, BruteForcePicker oracle) throws IOException {
        StringBuilder csv = new StringBuilder();
        csv.append("box_count,algorithm,queries,avg_ms,p95_ms,avg_tested_nodes,avg_tested_primitives,avg_culled_boxes,oracle_match_rate\n");

        System.out.println("=== STATIC RAY-PICKING BENCHMARK ===");
        System.out.printf(Locale.US, "%-10s | %-22s | %-10s | %-10s | %-10s | %-10s%n",
                "Boxes", "Algorithm", "Avg (ms)", "P95 (ms)", "Avg Prims", "Avg Culled");
        System.out.println("-------------------------------------------------------------------------------------");

        for (int n : SCENE_SIZES) {
            List<AABB> boxes = generateScene(n, 2026L + n);
            Ray[] warmupRays = generateRays(WARMUP_QUERIES, boxes, 7000L + n);
            Ray[] testRays = generateRays(MEASURED_QUERIES, boxes, 9000L + n);
            double tMax = 120.0;

            BVHPicker bvh = new BVHPicker(boxes, 32);

            for (Ray r : warmupRays) {
                oracle.pick(boxes, r, tMax);
                bvh.pick(r, tMax, null);
                bvh.pickFast(r, tMax);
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

            double[] traceTimesMs = new double[MEASURED_QUERIES];
            long traceNodes = 0, tracePrims = 0, traceCulled = 0;
            int traceMatches = 0;

            for (int i = 0; i < MEASURED_QUERIES; i++) {
                long t0 = System.nanoTime();
                PickingResult r = bvh.pick(testRays[i], tMax, null);
                long dt = System.nanoTime() - t0;
                traceTimesMs[i] = dt / 1_000_000.0;
                traceNodes += r.testedNodes;
                tracePrims += r.testedPrimitives;
                traceCulled += r.culledBoxes;

                PickingResult ref = oracle.pick(boxes, testRays[i], tMax);
                if (sameHit(r, ref)) {
                    traceMatches++;
                }
            }
            appendRow(csv, n, "BVH_FrontToBack", MEASURED_QUERIES, traceTimesMs,
                    (double) traceNodes / MEASURED_QUERIES,
                    (double) tracePrims / MEASURED_QUERIES,
                    (double) traceCulled / MEASURED_QUERIES,
                    (double) traceMatches / MEASURED_QUERIES);
            printRow(n, "BVH_FrontToBack", traceTimesMs,
                    (double) tracePrims / MEASURED_QUERIES,
                    (double) traceCulled / MEASURED_QUERIES);

            double[] fastTimesMs = new double[MEASURED_QUERIES];
            long fastNodes = 0, fastPrims = 0, fastCulled = 0;
            int fastMatches = 0;

            for (int i = 0; i < MEASURED_QUERIES; i++) {
                long t0 = System.nanoTime();
                PickingResult r = bvh.pickFast(testRays[i], tMax);
                long dt = System.nanoTime() - t0;
                fastTimesMs[i] = dt / 1_000_000.0;
                fastNodes += r.testedNodes;
                fastPrims += r.testedPrimitives;
                fastCulled += r.culledBoxes;

                PickingResult ref = oracle.pick(boxes, testRays[i], tMax);
                if (sameHit(r, ref)) {
                    fastMatches++;
                }
            }
            appendRow(csv, n, "BVH_FrontToBack_Fast", MEASURED_QUERIES, fastTimesMs,
                    (double) fastNodes / MEASURED_QUERIES,
                    (double) fastPrims / MEASURED_QUERIES,
                    (double) fastCulled / MEASURED_QUERIES,
                    (double) fastMatches / MEASURED_QUERIES);
            printRow(n, "BVH_FrontToBack_Fast", fastTimesMs,
                    (double) fastPrims / MEASURED_QUERIES,
                    (double) fastCulled / MEASURED_QUERIES);
        }

        Files.writeString(csvPath, csv.toString(), StandardCharsets.UTF_8);
        System.out.println("Saved static CSV report to: " + csvPath.toAbsolutePath());
    }

    private static void runDynamicUpdateBenchmark(Path csvPath, BruteForcePicker oracle) throws IOException {
        StringBuilder csv = new StringBuilder();
        csv.append("box_count,mode,ops,avg_update_ms,p95_update_ms,post_query_avg_ms,post_avg_tested_prims,oracle_match_rate\n");

        System.out.println("\n=== DYNAMIC UPDATE BENCHMARK (REFIT VS REBUILD) ===");
        System.out.printf(Locale.US, "%-10s | %-18s | %-12s | %-12s | %-12s | %-10s%n",
                "Boxes", "Mode", "Upd Avg(ms)", "Upd P95(ms)", "Query(ms)", "Post Prims");
        System.out.println("-------------------------------------------------------------------------------------");

        for (int n : SCENE_SIZES) {
            List<AABB> baseBoxes = generateScene(n, 4040L + n);
            Ray[] evalRays = generateRays(200, baseBoxes, 5050L + n);
            double tMax = 120.0;

            BVHPicker refitBvh = new BVHPicker(baseBoxes, DYNAMIC_OPS + 1000);
            double[] refitTimes = new double[DYNAMIC_OPS];
            Random rng1 = new Random(888L + n);
            for (int op = 0; op < DYNAMIC_OPS; op++) {
                AABB target = baseBoxes.get(rng1.nextInt(n));
                double dx = (rng1.nextDouble() - 0.5) * 1.5;
                double dy = (rng1.nextDouble() - 0.5) * 1.5;
                double dz = (rng1.nextDouble() - 0.5) * 1.5;
                long t0 = System.nanoTime();
                refitBvh.moveBox(target.id, target.minX + dx, target.minY + dy, target.minZ + dz,
                        target.maxX + dx, target.maxY + dy, target.maxZ + dz);
                refitTimes[op] = (System.nanoTime() - t0) / 1_000_000.0;
            }
            QueryStats refitQuery = evalQueries(refitBvh, oracle, evalRays, tMax);
            csv.append(String.format(Locale.US, "%d,%s,%d,%.6f,%.6f,%.6f,%.2f,%.4f%n",
                    n, "RefitOnly", DYNAMIC_OPS, average(refitTimes), percentile(refitTimes, 0.95),
                    refitQuery.avgMs, refitQuery.avgPrims, refitQuery.matchRate));
            System.out.printf(Locale.US, "%-10d | %-18s | %-12.4f | %-12.4f | %-12.4f | %-10.1f%n",
                    n, "RefitOnly", average(refitTimes), percentile(refitTimes, 0.95),
                    refitQuery.avgMs, refitQuery.avgPrims);

            BVHPicker rebuildBvh = new BVHPicker(baseBoxes, 1);
            int rebuildSamples = Math.min(25, DYNAMIC_OPS);
            double[] rebuildTimes = new double[rebuildSamples];
            Random rng2 = new Random(888L + n);
            for (int op = 0; op < rebuildSamples; op++) {
                AABB target = baseBoxes.get(rng2.nextInt(n));
                double dx = (rng2.nextDouble() - 0.5) * 1.5;
                double dy = (rng2.nextDouble() - 0.5) * 1.5;
                double dz = (rng2.nextDouble() - 0.5) * 1.5;
                long t0 = System.nanoTime();
                rebuildBvh.moveBox(target.id, target.minX + dx, target.minY + dy, target.minZ + dz,
                        target.maxX + dx, target.maxY + dy, target.maxZ + dz);
                rebuildTimes[op] = (System.nanoTime() - t0) / 1_000_000.0;
            }
            QueryStats rebuildQuery = evalQueries(rebuildBvh, oracle, evalRays, tMax);
            csv.append(String.format(Locale.US, "%d,%s,%d,%.6f,%.6f,%.6f,%.2f,%.4f%n",
                    n, "FullRebuild", rebuildSamples, average(rebuildTimes), percentile(rebuildTimes, 0.95),
                    rebuildQuery.avgMs, rebuildQuery.avgPrims, rebuildQuery.matchRate));
            System.out.printf(Locale.US, "%-10d | %-18s | %-12.4f | %-12.4f | %-12.4f | %-10.1f%n",
                    n, "FullRebuild", average(rebuildTimes), percentile(rebuildTimes, 0.95),
                    rebuildQuery.avgMs, rebuildQuery.avgPrims);
        }

        Files.writeString(csvPath, csv.toString(), StandardCharsets.UTF_8);
        System.out.println("Saved dynamic CSV report to: " + csvPath.toAbsolutePath());
    }

    private static class QueryStats {
        final double avgMs;
        final double avgPrims;
        final double matchRate;

        QueryStats(double avgMs, double avgPrims, double matchRate) {
            this.avgMs = avgMs;
            this.avgPrims = avgPrims;
            this.matchRate = matchRate;
        }
    }

    private static QueryStats evalQueries(BVHPicker bvh, BruteForcePicker oracle, Ray[] rays, double tMax) {
        List<AABB> currentBoxes = bvh.getBoxes();
        double[] times = new double[rays.length];
        long prims = 0;
        int matches = 0;
        for (int i = 0; i < rays.length; i++) {
            long t0 = System.nanoTime();
            PickingResult r = bvh.pickFast(rays[i], tMax);
            times[i] = (System.nanoTime() - t0) / 1_000_000.0;
            prims += r.testedPrimitives;

            PickingResult ref = oracle.pick(currentBoxes, rays[i], tMax);
            if (sameHit(r, ref)) {
                matches++;
            }
        }
        return new QueryStats(average(times), (double) prims / rays.length, (double) matches / rays.length);
    }

    private static boolean sameHit(PickingResult a, PickingResult b) {
        boolean sameId = (a.hitId == null && b.hitId == null)
                || (a.hitId != null && a.hitId.equals(b.hitId));
        boolean sameT = (a.hitId == null && b.hitId == null)
                || (Math.abs(a.t - b.t) <= 1e-5);
        return sameId && sameT;
    }

    private static Path resolveResultsDir() {
        Path fromCore = Path.of("../benchmark-results");
        if (Files.exists(fromCore)) {
            return fromCore;
        }
        return Path.of("benchmark-results");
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
        System.out.printf(Locale.US, "%-10d | %-22s | %-10.4f | %-10.4f | %-10.1f | %-10.1f%n",
                boxCount, algo, average(timesMs), percentile(timesMs, 0.95), avgPrims, avgCulled);
    }
}