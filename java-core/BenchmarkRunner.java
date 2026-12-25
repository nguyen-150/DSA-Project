import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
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
        if (args.length == 0 || !args[0].equals("demo")) {
            Files.createDirectories(resultsDir);
        }

        if (args.length > 0 && args[0].equals("lidar")) {   // chỉ chạy benchmark lidar, không ghi đè CSV khác
            runLidarThroughputBenchmark(resultsDir.resolve("lidar_throughput.csv"));
            return;
        }

        if (args.length > 0 && args[0].equals("demo")) {    // bảng time/space complexity, chỉ in ra terminal
            int maxN = args.length > 1 ? Integer.parseInt(args[1]) : 64000;
            int rays = args.length > 2 ? Integer.parseInt(args[2]) : 500;
            runDemoBenchmark(maxN, rays, new BruteForcePicker());
            return;
        }

        BruteForcePicker oracle = new BruteForcePicker();
        runStaticQueryBenchmark(resultsDir.resolve("bvh_vs_oracle.csv"), oracle);
        runDynamicUpdateBenchmark(resultsDir.resolve("dynamic_refit_vs_rebuild.csv"), oracle);
        runMemoryBenchmark(resultsDir.resolve("memory_usage.csv"));
        runDistributionBenchmark(resultsDir.resolve("distributions_worst_case.csv"), oracle);
        runLidarThroughputBenchmark(resultsDir.resolve("lidar_throughput.csv"));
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
                oracle.pickFast(boxes, r, tMax);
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

            // Brute-force "sạch": không tạo danh sách id. Đây mới là đường cơ sở công bằng để so với
            // BVH_FrontToBack_Fast (BruteForceOracle và BVH_FrontToBack phải cộng thêm chi phí O(N) để ghi vết).
            double[] oracleFastTimesMs = new double[MEASURED_QUERIES];
            for (int i = 0; i < MEASURED_QUERIES; i++) {
                long t0 = System.nanoTime();
                oracle.pickFast(boxes, testRays[i], tMax);
                oracleFastTimesMs[i] = (System.nanoTime() - t0) / 1_000_000.0;
            }
            appendRow(csv, n, "BruteForce_Fast", MEASURED_QUERIES, oracleFastTimesMs,
                    0.0, (double) n, 0.0, 1.0);
            printRow(n, "BruteForce_Fast", oracleFastTimesMs, (double) n, 0.0);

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
        csv.append("box_count,mode,ops,avg_update_ms,p95_update_ms,post_query_avg_ms,post_avg_tested_prims,oracle_match_rate,tree_cost,rebuilds\n");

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
            csv.append(String.format(Locale.US, "%d,%s,%d,%.6f,%.6f,%.6f,%.2f,%.4f,%.4f,%d%n",
                    n, "RefitOnly", DYNAMIC_OPS, average(refitTimes), percentile(refitTimes, 0.95),
                    refitQuery.avgMs, refitQuery.avgPrims, refitQuery.matchRate,
                    refitBvh.treeCost(), refitBvh.getRebuildCount() - 1));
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
            csv.append(String.format(Locale.US, "%d,%s,%d,%.6f,%.6f,%.6f,%.2f,%.4f,%.4f,%d%n",
                    n, "FullRebuild", rebuildSamples, average(rebuildTimes), percentile(rebuildTimes, 0.95),
                    rebuildQuery.avgMs, rebuildQuery.avgPrims, rebuildQuery.matchRate,
                    rebuildBvh.treeCost(), rebuildBvh.getRebuildCount() - 1));
            System.out.printf(Locale.US, "%-10d | %-18s | %-12.4f | %-12.4f | %-12.4f | %-10.1f%n",
                    n, "FullRebuild", average(rebuildTimes), percentile(rebuildTimes, 0.95),
                    rebuildQuery.avgMs, rebuildQuery.avgPrims);

            // Chế độ lai: refit mỗi thao tác, chỉ rebuild khi hộp cha phình quá 2x so với lúc dựng.
            // Chi phí rebuild được "chia đều" vào avg_update_ms nên so sánh được với hai chế độ trên.
            BVHPicker hybridBvh = new BVHPicker(baseBoxes, Integer.MAX_VALUE, BVHPicker.Strategy.MEDIAN, 2.0);
            double[] hybridTimes = new double[DYNAMIC_OPS];
            Random rng3 = new Random(888L + n);
            for (int op = 0; op < DYNAMIC_OPS; op++) {
                AABB target = baseBoxes.get(rng3.nextInt(n));
                double dx = (rng3.nextDouble() - 0.5) * 1.5;
                double dy = (rng3.nextDouble() - 0.5) * 1.5;
                double dz = (rng3.nextDouble() - 0.5) * 1.5;
                long t0 = System.nanoTime();
                hybridBvh.moveBox(target.id, target.minX + dx, target.minY + dy, target.minZ + dz,
                        target.maxX + dx, target.maxY + dy, target.maxZ + dz);
                hybridTimes[op] = (System.nanoTime() - t0) / 1_000_000.0;
            }
            QueryStats hybridQuery = evalQueries(hybridBvh, oracle, evalRays, tMax);
            csv.append(String.format(Locale.US, "%d,%s,%d,%.6f,%.6f,%.6f,%.2f,%.4f,%.4f,%d%n",
                    n, "RefitInflation2x", DYNAMIC_OPS, average(hybridTimes), percentile(hybridTimes, 0.95),
                    hybridQuery.avgMs, hybridQuery.avgPrims, hybridQuery.matchRate,
                    hybridBvh.treeCost(), hybridBvh.getRebuildCount() - 1));
            System.out.printf(Locale.US, "%-10d | %-18s | %-12.4f | %-12.4f | %-12.4f | %-10.1f%n",
                    n, "RefitInflation2x", average(hybridTimes), percentile(hybridTimes, 0.95),
                    hybridQuery.avgMs, hybridQuery.avgPrims);
        }

        Files.writeString(csvPath, csv.toString(), StandardCharsets.UTF_8);
        System.out.println("Saved dynamic CSV report to: " + csvPath.toAbsolutePath());
    }

    // ------------------------------------------------------------------ bộ nhớ (Peak RAM)

    private static long usedHeapAfterGc() {
        for (int i = 0; i < 3; i++) {
            System.gc();
        }
        try {
            Thread.sleep(50);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        Runtime rt = Runtime.getRuntime();
        return rt.totalMemory() - rt.freeMemory();
    }

    private static void resetHeapPeaks() {
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() == MemoryType.HEAP) {
                pool.resetPeakUsage();
            }
        }
    }

    /** Tổng đỉnh sử dụng của các vùng heap: cận trên của peak heap (các vùng không nhất thiết đạt đỉnh cùng lúc). */
    private static double heapPeakMb() {
        long sum = 0;
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() == MemoryType.HEAP) {
                sum += pool.getPeakUsage().getUsed();
            }
        }
        return sum / (1024.0 * 1024.0);
    }

    /**
     * Đo bộ nhớ và chi phí dựng cây cho từng quy mô và từng cách chia nút (MEDIAN / SAH).
     * scene_mb: heap giữ lại bởi danh sách hộp; bvh_mb: heap giữ lại thêm bởi cây BVH (sau GC);
     * peak_heap_mb: cận trên đỉnh heap trong lúc dựng cây và chạy 200 truy vấn.
     */
    private static void runMemoryBenchmark(Path csvPath) throws IOException {
        StringBuilder csv = new StringBuilder();
        csv.append("box_count,strategy,build_ms,scene_mb,bvh_mb,peak_heap_mb,node_count,max_depth,tree_cost\n");

        System.out.println("\n=== MEMORY & BUILD BENCHMARK ===");
        System.out.printf(Locale.US, "%-10s | %-8s | %-10s | %-9s | %-9s | %-12s | %-9s | %-6s%n",
                "Boxes", "Strategy", "Build(ms)", "Scene MB", "BVH MB", "Peak heap MB", "Nodes", "Depth");
        System.out.println("-------------------------------------------------------------------------------------");

        // Khởi động JIT cho cả hai cách dựng cây trước khi đo thời gian build
        List<AABB> warmScene = generateScene(2000, 1L);
        for (int i = 0; i < 40; i++) {
            for (BVHPicker.Strategy strategy : BVHPicker.Strategy.values()) {
                BVHPicker warm = new BVHPicker(warmScene, 32, strategy);
if (warm.size() != 2000) throw new IllegalStateException();
            }
        }

        double mb = 1024.0 * 1024.0;
        for (int n : SCENE_SIZES) {
            for (BVHPicker.Strategy strategy : BVHPicker.Strategy.values()) {
                long base0 = usedHeapAfterGc();
                List<AABB> boxes = generateScene(n, 2026L + n);
                long sceneBytes = Math.max(0L, usedHeapAfterGc() - base0);   // < nhiễu GC ở quy mô nhỏ nên chặn dưới bằng 0

                resetHeapPeaks();
                long base1 = usedHeapAfterGc();
                BVHPicker bvh = new BVHPicker(boxes, 32, strategy);
                long bvhBytes = Math.max(0L, usedHeapAfterGc() - base1);

                Ray[] rays = generateRays(200, boxes, 9000L + n);
                for (Ray r : rays) {
                    bvh.pickFast(r, 120.0);
                }
                double peakMb = heapPeakMb();

                double bestBuildMs = Double.POSITIVE_INFINITY;
                for (int rep = 0; rep < 6; rep++) {   // 6 lần dựng, lấy nhỏ nhất (loại nhiễu JIT)
                    long t0 = System.nanoTime();
                    BVHPicker tmp = new BVHPicker(boxes, 32, strategy);
                    bestBuildMs = Math.min(bestBuildMs, (System.nanoTime() - t0) / 1_000_000.0);
                    if (tmp.size() != n) {
                        throw new IllegalStateException("size mismatch");
                    }
                }

                csv.append(String.format(Locale.US, "%d,%s,%.3f,%.3f,%.3f,%.3f,%d,%d,%.4f%n",
                        n, strategy, bestBuildMs, sceneBytes / mb, bvhBytes / mb, peakMb,
                        bvh.nodeCount(), bvh.maxDepth(), bvh.treeCost()));
                System.out.printf(Locale.US, "%-10d | %-8s | %-10.2f | %-9.2f | %-9.2f | %-12.2f | %-9d | %-6d%n",
                        n, strategy, bestBuildMs, sceneBytes / mb, bvhBytes / mb, peakMb,
                        bvh.nodeCount(), bvh.maxDepth());
            }
        }

        Files.writeString(csvPath, csv.toString(), StandardCharsets.UTF_8);
        System.out.println("Saved memory CSV report to: " + csvPath.toAbsolutePath());
    }

    // ------------------------------------------------------------------ ca xấu và phân bố khác

    private static final String[] DISTRIBUTIONS = {"uniform", "clustered", "grid_face_rays", "nested_overlap", "coplanar_ties", "all_miss"};

    /**
     * So BruteForce_Fast với BVH (MEDIAN và SAH, đều dùng pickFast) trên nhiều phân bố cảnh:
     *  uniform        - hộp rải đều ngẫu nhiên
     *  clustered      - cụm hộp (giống benchmark tĩnh)
     *  grid_face_rays - lưới hộp chạm mặt nhau, tia song song trục nằm đúng trên mặt (ca biên ở quy mô lớn)
     *  nested_overlap - hộp lồng nhau quanh một tâm; BVH vẫn cắt tỉa tốt nhờ duyệt gần trước + dừng sớm
     *  coplanar_ties  - CA XẤU THẬT: mọi hộp chung mặt trước x=10 và cùng chứa đường đi của tia, nên mọi hộp có
     *                   cùng t = 10; không nút nào bị cắt được (cần tie-break theo id), BVH suy biến về O(N)
     *  all_miss       - ca tốt nhất: mọi tia hướng ra xa cảnh
     */
    private static void runDistributionBenchmark(Path csvPath, BruteForcePicker oracle) throws IOException {
        int[] sizes = {10000, 100000};
        int warm = 100;
        int measured = 300;
        double tMax = 120.0;

        StringBuilder csv = new StringBuilder();
        csv.append("distribution,box_count,algorithm,queries,avg_ms,p95_ms,avg_tested_nodes,avg_tested_primitives,hit_rate,oracle_match_rate\n");

        System.out.println("\n=== DISTRIBUTION / WORST-CASE BENCHMARK ===");
        System.out.printf(Locale.US, "%-15s | %-8s | %-18s | %-9s | %-9s | %-10s | %-8s%n",
                "Distribution", "Boxes", "Algorithm", "Avg (ms)", "P95 (ms)", "Avg Prims", "HitRate");
        System.out.println("-------------------------------------------------------------------------------------");

        for (String dist : DISTRIBUTIONS) {
            for (int n : sizes) {
                long seed = 31L * n + dist.hashCode();
                List<AABB> boxes = generateDistribution(dist, n, seed);
                Ray[] warmRays = generateDistributionRays(dist, warm, boxes, seed + 1);
                Ray[] rays = generateDistributionRays(dist, measured, boxes, seed + 2);

                BVHPicker median = new BVHPicker(boxes, 32, BVHPicker.Strategy.MEDIAN);
                BVHPicker sah = new BVHPicker(boxes, 32, BVHPicker.Strategy.SAH);

                for (Ray r : warmRays) {
                    oracle.pickFast(boxes, r, tMax);
                    median.pickFast(r, tMax);
                    sah.pickFast(r, tMax);
                }

                PickingResult[] ref = new PickingResult[measured];
                for (int i = 0; i < measured; i++) {
                    ref[i] = oracle.pick(boxes, rays[i], tMax);
                }

                for (int a = 0; a < 3; a++) {
                    String name = (a == 0) ? "BruteForce_Fast" : (a == 1 ? "BVH_Median_Fast" : "BVH_SAH_Fast");
                    double[] times = new double[measured];
                    long nodes = 0, prims = 0;
                    int hits = 0, matches = 0;
                    for (int i = 0; i < measured; i++) {
                        long t0 = System.nanoTime();
                        PickingResult r = (a == 0) ? oracle.pickFast(boxes, rays[i], tMax)
                                : (a == 1 ? median.pickFast(rays[i], tMax) : sah.pickFast(rays[i], tMax));
                        times[i] = (System.nanoTime() - t0) / 1_000_000.0;
                        nodes += r.testedNodes;
                        prims += r.testedPrimitives;
                        if (r.hitId != null) hits++;
                        if (sameHit(r, ref[i])) matches++;
                    }
                    csv.append(String.format(Locale.US, "%s,%d,%s,%d,%.6f,%.6f,%.2f,%.2f,%.4f,%.4f%n",
                            dist, n, name, measured, average(times), percentile(times, 0.95),
                            (double) nodes / measured, (double) prims / measured,
                            (double) hits / measured, (double) matches / measured));
                    System.out.printf(Locale.US, "%-15s | %-8d | %-18s | %-9.4f | %-9.4f | %-10.1f | %-8.2f%n",
                            dist, n, name, average(times), percentile(times, 0.95),
                            (double) prims / measured, (double) hits / measured);
                }
            }
        }

        Files.writeString(csvPath, csv.toString(), StandardCharsets.UTF_8);
        System.out.println("Saved distribution CSV report to: " + csvPath.toAbsolutePath());
    }

    private static List<AABB> generateDistribution(String dist, int n, long seed) {
        Random rng = new Random(seed);
        switch (dist) {
            case "clustered" -> {
                return generateScene(n, seed);
            }
            case "grid_face_rays" -> {
                int side = (int) Math.ceil(Math.cbrt(n));
                List<AABB> list = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    int x = i % side, y = (i / side) % side, z = i / (side * side);
                    list.add(new AABB("obj_" + i, x, y, z, x + 1.0, y + 1.0, z + 1.0));   // chạm mặt nhau
                }
                return list;
            }
            case "coplanar_ties" -> {
                List<AABB> list = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    double h = 2.0 + rng.nextDouble() * 3.0;                  // nửa cạnh trong mặt phẳng YZ
                    double cy = (rng.nextDouble() - 0.5), cz = (rng.nextDouble() - 0.5);
                    double depth = 1.0 + rng.nextDouble() * 4.0;
                    list.add(new AABB("obj_" + i, 10.0, cy - h, cz - h, 10.0 + depth, cy + h, cz + h));
                }
                return list;
            }
            case "nested_overlap" -> {
                List<AABB> list = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    double h = 0.5 + rng.nextDouble() * 15.0;                 // nửa cạnh 0.5..15.5
                    double cx = (rng.nextDouble() - 0.5), cy = (rng.nextDouble() - 0.5), cz = (rng.nextDouble() - 0.5);
                    list.add(new AABB("obj_" + i, cx - h, cy - h, cz - h, cx + h, cy + h, cz + h));
                }
                return list;
            }
            default -> {   // uniform, all_miss
                List<AABB> list = new ArrayList<>(n);
                double spread = 8.0 * Math.cbrt(n / 1000.0) * 5.0;           // mật độ gần như cố định khi n tăng
                for (int i = 0; i < n; i++) {
                    double cx = (rng.nextDouble() - 0.5) * spread;
                    double cy = (rng.nextDouble() - 0.5) * spread;
                    double cz = (rng.nextDouble() - 0.5) * spread;
                    double sx = 0.5 + rng.nextDouble() * 1.5;
                    double sy = 0.5 + rng.nextDouble() * 1.5;
                    double sz = 0.5 + rng.nextDouble() * 1.5;
                    list.add(new AABB("obj_" + i, cx - 0.5 * sx, cy - 0.5 * sy, cz - 0.5 * sz,
                            cx + 0.5 * sx, cy + 0.5 * sy, cz + 0.5 * sz));
                }
                return list;
            }
        }
    }

    private static Ray[] generateDistributionRays(String dist, int count, List<AABB> boxes, long seed) {
        Random rng = new Random(seed);
        Ray[] rays = new Ray[count];
        switch (dist) {
            case "grid_face_rays" -> {
                int side = (int) Math.ceil(Math.cbrt(boxes.size()));
                for (int i = 0; i < count; i++) {
                    // gốc tia có tọa độ nguyên -> nằm đúng trên mặt/cạnh hộp; hướng song song một trục
                    double a = rng.nextInt(side + 1), b = rng.nextInt(side + 1);
                    switch (i % 3) {
                        case 0 -> rays[i] = new Ray(-5.0, a, b, 1.0, 0.0, 0.0);
                        case 1 -> rays[i] = new Ray(a, -5.0, b, 0.0, 1.0, 0.0);
                        default -> rays[i] = new Ray(a, b, -5.0, 0.0, 0.0, 1.0);
                    }
                }
                return rays;
            }
            case "coplanar_ties" -> {
                for (int i = 0; i < count; i++) {
                    // tia +X từ x=0, (y, z) trong [-1, 1]: xuyên mặt trước x=10 của MỌI hộp tại cùng t = 10
                    rays[i] = new Ray(0.0, (rng.nextDouble() - 0.5) * 2.0, (rng.nextDouble() - 0.5) * 2.0, 1.0, 0.0, 0.0);
                }
                return rays;
            }
            case "nested_overlap" -> {
                for (int i = 0; i < count; i++) {
                    // từ ngoài (cách tâm 40..60) bắn vào gần tâm: xuyên qua mọi hộp lồng nhau
                    double dx = rng.nextGaussian(), dy = rng.nextGaussian(), dz = rng.nextGaussian();
                    double len = Math.sqrt(dx * dx + dy * dy + dz * dz) + 1e-9;
                    double r = 40.0 + rng.nextDouble() * 20.0;
                    rays[i] = new Ray(dx / len * r, dy / len * r, dz / len * r, -dx, -dy, -dz);
                }
                return rays;
            }
            case "all_miss" -> {
                for (int i = 0; i < count; i++) {
                    double dx = rng.nextGaussian(), dy = rng.nextGaussian(), dz = rng.nextGaussian();
                    double len = Math.sqrt(dx * dx + dy * dy + dz * dz) + 1e-9;
                    double spread = 8.0 * Math.cbrt(boxes.size() / 1000.0) * 5.0;
                    double r = spread * 2.0;                                   // ngoài cảnh, hướng ra xa tâm
                    rays[i] = new Ray(dx / len * r, dy / len * r, dz / len * r, dx, dy, dz);
                }
                return rays;
            }
            default -> {
                return generateRays(count, boxes, seed);
            }
        }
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

    // ------------------------------------------------------------------ J6: thông lượng chùm tia lidar

    private static final int[] LIDAR_ROBOTS = {1, 10, 50};
    private static final int[] LIDAR_MOVING_OBSTACLES = {1, 10, 50};
    private static final int LIDAR_DYNAMIC_ROBOTS = 10;
    private static final int LIDAR_WARMUP_FRAMES = 3;
    private static final int LIDAR_MIN_FRAMES = 3;
    private static final long LIDAR_MIN_NS = 300_000_000L;   // đo tối thiểu ~0.3 s cho mỗi cấu hình
    private static final double LIDAR_T_MAX = LidarScanner.T_MAX;

    /** Mỗi robot: vị trí cố định trong cảnh, heading xoay thêm 7 độ mỗi khung hình. */
    private static double[][] lidarRobots(int count, long seed) {
        Random rng = new Random(seed);
        double[][] r = new double[count][3];   // x, z, heading
        for (int i = 0; i < count; i++) {
            r[i][0] = (rng.nextDouble() - 0.5) * 60.0;
            r[i][1] = (rng.nextDouble() - 0.5) * 40.0;
            r[i][2] = rng.nextDouble() * 360.0;
        }
        return r;
    }

    private static double lidarFrameBvh(BVHPicker bvh, double[][] robots, int frame, double[] out) {
        double sum = 0.0;
        for (double[] rb : robots) {
            LidarScanner.scanFast(bvh, rb[0], rb[1], rb[2] + 7.0 * frame, LIDAR_T_MAX, out);
            for (double v : out) sum += v;
        }
        return sum;
    }

    private static double lidarFrameBrute(BruteForcePicker bf, List<AABB> boxes, double[][] robots, int frame, double[] out) {
        double sum = 0.0;
        for (double[] rb : robots) {
            LidarScanner.scanFastBrute(bf, boxes, rb[0], rb[1], rb[2] + 7.0 * frame, LIDAR_T_MAX, out);
            for (double v : out) sum += v;
        }
        return sum;
    }

    private static void lidarRow(StringBuilder csv, String mode, int n, int robots, int moving, String algo,
                                 int frames, long totalNs, long updateNs) {
        int raysPerFrame = robots * LidarScanner.RAYS;
        double avgFrameMs = totalNs / 1e6 / frames;
        double raysPerSec = (double) raysPerFrame * frames / (totalNs / 1e9);
        double avgUpdateMs = updateNs / 1e6 / frames;
        csv.append(String.format(Locale.US, "%s,%d,%d,%d,%s,%d,%d,%.6f,%.1f,%.6f%n",
                mode, n, robots, moving, algo, frames, raysPerFrame, avgFrameMs, raysPerSec, avgUpdateMs));
        System.out.printf(Locale.US, "%-8s | %7d boxes | R=%-3d M=%-3d | %-22s | %12.0f rays/s | frame %.3f ms (update %.3f ms)%n",
                mode, n, robots, moving, algo, raysPerSec, avgFrameMs, avgUpdateMs);
    }

    private static void runLidarThroughputBenchmark(Path csvPath) throws IOException {
        StringBuilder csv = new StringBuilder();
        csv.append("mode,box_count,robots,moving_obstacles,algorithm,frames,rays_per_frame,avg_frame_ms,rays_per_sec,avg_update_ms\n");
        double[] out = new double[LidarScanner.RAYS];
        BruteForcePicker bf = new BruteForcePicker();

        System.out.println("=== LIDAR BEAM THROUGHPUT BENCHMARK (72 rays per robot) ===");

        // --- tĩnh: BruteForce_Fast vs BVH_FrontToBack_Fast
        for (int n : SCENE_SIZES) {
            List<AABB> boxes = generateScene(n, 2026L + n);
            BVHPicker bvh = new BVHPicker(boxes, 32);
            for (int rc : LIDAR_ROBOTS) {
                double[][] robots = lidarRobots(rc, 5000L + n + rc);

                for (int f = 0; f < LIDAR_WARMUP_FRAMES; f++) {
                    lidarFrameBrute(bf, boxes, robots, f, out);
                    lidarFrameBvh(bvh, robots, f, out);
                }

                int frames = 0;
                long total = 0;
                double bfSum = 0.0;
                while (frames < LIDAR_MIN_FRAMES || total < LIDAR_MIN_NS) {
                    long t0 = System.nanoTime();
                    bfSum = lidarFrameBrute(bf, boxes, robots, frames, out);
                    total += System.nanoTime() - t0;
                    frames++;
                    if (frames >= 50) break;
                }
                lidarRow(csv, "static", n, rc, 0, "BruteForce_Fast", frames, total, 0L);

                frames = 0;
                total = 0;
                double bvhSum = 0.0;
                while (frames < LIDAR_MIN_FRAMES || total < LIDAR_MIN_NS) {
                    long t0 = System.nanoTime();
                    bvhSum = lidarFrameBvh(bvh, robots, frames, out);
                    total += System.nanoTime() - t0;
                    frames++;
                    if (frames >= 2000) break;
                }
                lidarRow(csv, "static", n, rc, 0, "BVH_FrontToBack_Fast", frames, total, 0L);

                // hai thuật toán phải cho cùng tổng khoảng cách trên cùng một khung hình
                double a = lidarFrameBrute(bf, boxes, robots, 0, out);
                double b = lidarFrameBvh(bvh, robots, 0, out);
                if (Math.abs(a - b) > 1e-3) {
                    throw new AssertionError("Lidar benchmark mismatch n=" + n + " R=" + rc + ": brute=" + a + " bvh=" + b);
                }
            }
        }

        // --- động: M vật cản di chuyển mỗi khung hình rồi quét; so refit và rebuild
        for (int n : SCENE_SIZES) {
            List<AABB> boxes = generateScene(n, 2026L + n);
            double[][] robots = lidarRobots(LIDAR_DYNAMIC_ROBOTS, 7000L + n);
            for (int m : LIDAR_MOVING_OBSTACLES) {
                String[] algos = {"BVH_Refit", "BVH_Rebuild"};
                int[] thresholds = {Integer.MAX_VALUE, 1};   // refit: không bao giờ rebuild; rebuild: mỗi lần moveBox
                for (int k = 0; k < 2; k++) {
                    BVHPicker bvh = new BVHPicker(boxes, thresholds[k]);
                    Random rng = new Random(31L * n + m);
                    List<AABB> movers = new ArrayList<>(boxes.subList(0, m));
                    double[][] vel = new double[m][3];
                    for (int i = 0; i < m; i++) {
                        vel[i][0] = (rng.nextDouble() - 0.5) * 0.6;
                        vel[i][1] = (rng.nextDouble() - 0.5) * 0.6;
                        vel[i][2] = (rng.nextDouble() - 0.5) * 0.6;
                    }

                    long totalNs = 0, updateNs = 0;
                    int measured = 0;
                    for (int f = 0; f < 10_000; f++) {
                        long t0 = System.nanoTime();
                        for (int i = 0; i < m; i++) {
                            AABB o = movers.get(i);
                            double dx = vel[i][0], dy = vel[i][1], dz = vel[i][2];
                            AABB moved = new AABB(o.id, o.minX + dx, o.minY + dy, o.minZ + dz,
                                    o.maxX + dx, o.maxY + dy, o.maxZ + dz);
                            movers.set(i, moved);
                            bvh.moveBox(moved.id, moved.minX, moved.minY, moved.minZ, moved.maxX, moved.maxY, moved.maxZ);
                        }
                        long t1 = System.nanoTime();
                        lidarFrameBvh(bvh, robots, f, out);
                        long t2 = System.nanoTime();
                        if (f >= LIDAR_WARMUP_FRAMES) {
                            updateNs += t1 - t0;
                            totalNs += t2 - t0;
                            measured++;
                            if (measured >= LIDAR_MIN_FRAMES && totalNs >= LIDAR_MIN_NS) break;
                        }
                    }
                    lidarRow(csv, "dynamic", n, LIDAR_DYNAMIC_ROBOTS, m, algos[k], measured, totalNs, updateNs);
                }
            }
        }

        Files.writeString(csvPath, csv.toString(), StandardCharsets.UTF_8);
        System.out.println("Saved lidar throughput CSV report to: " + csvPath.toAbsolutePath());
    }

    private static boolean sameHit(PickingResult a, PickingResult b) {
        boolean sameId = (a.hitId == null && b.hitId == null)
                || (a.hitId != null && a.hitId.equals(b.hitId));
        boolean sameT = (a.hitId == null && b.hitId == null)
                || (Math.abs(a.t - b.t) <= 1e-5);
        return sameId && sameT;
    }

    // ------------------------------------------------------------------ demo: time & space complexity

    private static void runDemoBenchmark(int maxN, int rayCount, BruteForcePicker oracle) {
        maxN = Math.max(1000, maxN);
        rayCount = Math.max(1, rayCount);

        System.out.println("\n=== THEORY (N = boxes, R = rays) ===");
        System.out.println("                      Brute force    BVH (median split, this code)");
        System.out.println("Build time            none           O(N log^2 N)   (re-sorts at every level)");
        System.out.println("Query time, typical   O(R*N)         about O(R log N)");
        System.out.println("Query time, worst     O(R*N)         O(R*N)         (heavily overlapping boxes)");
        System.out.println("Extra space           O(1)           O(N)           (nodes + lookup tables)");

        // Khởi động JIT trước khi đo
        List<AABB> warm = generateDistribution("uniform", 2000, 1L);
        Ray[] warmRays = generateDistributionRays("uniform", 200, warm, 2L);
        for (int i = 0; i < 30; i++) {
            BVHPicker tree = new BVHPicker(warm, 32);
            for (Ray r : warmRays) {
                tree.pickFast(r, 1e9);
                oracle.pickFast(warm, r, 1e9);
            }
        }

        usedHeapAfterGc();   // lần GC đầu dọn rác khởi động, tránh làm sai số đo bộ nhớ đầu tiên
        demoTable("uniform", "TYPICAL CASE: boxes spread evenly, same density for every N", maxN, rayCount, oracle);
        demoTable("coplanar_ties", "WORST CASE: every box overlaps and is hit at the same t", maxN, rayCount, oracle);

        System.out.println("\nHow to read: x2 columns = value at this N divided by value at the previous N.");
        System.out.println("  O(N) is about 2.0, O(N log^2 N) a bit above 2, O(log N) a bit above 1.0.");
        System.out.println("Timings depend on the machine and JVM; they support the theory, they do not prove it.");
    }

    private static void demoTable(String dist, String title, int maxN, int rayCount, BruteForcePicker oracle) {
        System.out.println("\n=== " + title + " (R = " + rayCount + ") ===");
        System.out.printf("%7s | %9s %5s | %10s %5s | %9s %5s %8s | %9s | %7s %5s %8s | %5s%n",
                "N", "build ms", "x2", "brute us", "x2", "BVH us", "x2", "speedup",
                "tests/ray", "nodes", "depth", "BVH MB", "wrong");

        double lastBuild = 0, lastBrute = 0, lastBvh = 0;
        for (long n = 1000; n <= maxN; n *= 2) {
            int size = (int) n;
            List<AABB> boxes = generateDistribution(dist, size, 2026L + size);
            Ray[] rays = generateDistributionRays(dist, rayCount, boxes, 9000L + size);

            usedHeapAfterGc();
            long before = usedHeapAfterGc();
            BVHPicker bvh = new BVHPicker(boxes, 32);
            double mb = Math.max(0L, usedHeapAfterGc() - before) / (1024.0 * 1024.0);

            double build = Double.MAX_VALUE, brute = Double.MAX_VALUE, fast = Double.MAX_VALUE;
            for (int rep = 0; rep < 5; rep++) {   // lấy lần nhanh nhất để loại nhiễu
                long t0 = System.nanoTime();
                BVHPicker tmp = new BVHPicker(boxes, 32);
                build = Math.min(build, (System.nanoTime() - t0) / 1e6);
                if (tmp.size() != size) throw new IllegalStateException("size mismatch");

                t0 = System.nanoTime();
                for (Ray r : rays) oracle.pickFast(boxes, r, 1e9);
                brute = Math.min(brute, (System.nanoTime() - t0) / 1e3 / rayCount);

                t0 = System.nanoTime();
                for (Ray r : rays) bvh.pickFast(r, 1e9);
                fast = Math.min(fast, (System.nanoTime() - t0) / 1e3 / rayCount);
            }

            long tests = 0;
            int wrong = 0;
            for (Ray r : rays) {
                PickingResult a = bvh.pickFast(r, 1e9);
                tests += a.testedPrimitives;
                if (!sameHit(a, oracle.pickFast(boxes, r, 1e9))) wrong++;
            }

            System.out.printf(Locale.US, "%7d | %9.2f %5s | %10.2f %5s | %9.2f %5s %7.1fx | %9.1f | %7d %5d %8.2f | %5d%n",
                    size, build, ratio(build, lastBuild), brute, ratio(brute, lastBrute), fast, ratio(fast, lastBvh),
                    brute / fast, (double) tests / rayCount, bvh.nodeCount(), bvh.maxDepth(), mb, wrong);
            lastBuild = build;
            lastBrute = brute;
            lastBvh = fast;
        }
    }

    private static String ratio(double now, double before) {
        return before > 0 ? String.format(Locale.US, "%.2f", now / before) : "-";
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