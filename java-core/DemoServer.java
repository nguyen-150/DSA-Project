import java.io.*;
import java.util.*;

public class DemoServer {
    static final double T_MAX = 60;
    static final BruteForcePicker oracle = new BruteForcePicker();
    static final List<AABB> boxes = new ArrayList<>();
    static final Map<String, Ray> rays = new TreeMap<>(
            Comparator.comparingInt((String s) -> Integer.parseInt(s.substring(4))));
    static BVHPicker bvh;
    static BVHPicker.Strategy strategy = BVHPicker.Strategy.MEDIAN;
    static Random rng = new Random(1);
    static int dim = 3, nextBox = 0, nextRay = 0;

    public static void main(String[] args) throws IOException {
        // "java DemoServer build [boxes] [seed]": print the build formulas in the terminal
        if (args.length > 0 && args[0].equals("build")) {
            init(args.length > 1 ? num(args[1]) : 15, 0, args.length > 2 ? num(args[2]) : 1, 3);
            for (BVHPicker.BuildStep s : bvh.explainBuild()) {
                System.out.println("----------------------------------------");
                System.out.println(s.text);
            }
            return;
        }
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        init(15, 8, 1, 3);
        String line;
        while ((line = in.readLine()) != null) {
            String[] p = line.trim().split(" ");
            try {
                switch (p[0]) {
                    case "INIT" -> init(num(p[1]), num(p[2]), num(p[3]), num(p[4]));
                    case "SCENE" -> { }
                    case "DIM" -> { dim = num(p[1]); rebuildTree(); }
                    case "ADD_BOX" -> addBox();
                    case "DEL_BOX" -> { bvh.removeBox(p[1]); boxes.removeIf(b -> b.id.equals(p[1])); }
                    case "ADD_RAY" -> addRay();
                    case "DEL_RAY" -> rays.remove(p[1]);
                    case "TRACE" -> { trace(p[1], false); continue; }
                    case "BRUTE" -> { trace(p[1], true); continue; }
                    case "TREE" -> { strategy = BVHPicker.Strategy.valueOf(p[1]); rebuildTree(); }
                    case "CASES" -> { sendScene(edgeCase()); continue; }
                    case "BUILD" -> { build(); continue; }
                    case "BENCH" -> { bench(num(p[1]), num(p[2])); continue; }
                    case "QUIT" -> { return; }
                    default -> throw new IllegalArgumentException("Unknown command");
                }
                sendScene();
            } catch (Exception e) {
                e.printStackTrace(); // goes to stderr
                send("{\"type\":\"error\",\"msg\":\"" + e.getClass().getSimpleName() + "\"}");
            }
        }
    }

    static int num(String s) { return Integer.parseInt(s); }

    static void send(String json) {
        System.out.println(json);
        System.out.flush();
    }

    static void init(int nBoxes, int nRays, int seed, int d) {
        dim = d;
        rng = new Random(seed);
        boxes.clear();
        rays.clear();
        nextBox = 0;
        nextRay = 0;
        bvh = new BVHPicker(new ArrayList<>(), 16, strategy);
        for (int i = 0; i < Math.min(nBoxes, 200); i++) addBox();
        bvh.rebuild();
        for (int i = 0; i < Math.min(nRays, 50); i++) addRay();
    }

    // 2D view = 3D data flattened onto the XZ plane; the originals are never changed
    static AABB flat(AABB b) {
        return dim == 3 ? b : new AABB(b.id, b.minX, -0.5, b.minZ, b.maxX, 0.5, b.maxZ);
    }

    static Ray flat(Ray r) {
        return dim == 3 ? r : new Ray(r.ox, 0, r.oz, r.dx, 0, r.dz);
    }

    static List<AABB> view() {
        List<AABB> list = new ArrayList<>();
        for (AABB b : boxes) list.add(flat(b));
        return list;
    }

    static void rebuildTree() { bvh = new BVHPicker(view(), 16, strategy); }



    static double rnd(double half) { return (rng.nextDouble() * 2 - 1) * half; }

    static void addBox() {
        if (boxes.size() >= 200) return;
        double x = rnd(9), y = rnd(5), z = rnd(9);
        double h = 0.4 + rng.nextDouble() * 0.6;
        AABB b = new AABB(String.format("box_%03d", nextBox++), x - h, y - h, z - h, x + h, y + h, z + h);
        boxes.add(b);
        bvh.addBox(flat(b));
    }

static int caseNo = 0; // which edge case is shown next

// Each press shows one small scene that targets exactly one bug
static String edgeCase() {
    boxes.clear();
    rays.clear();
    int c = caseNo;
    caseNo = (caseNo + 1) % 4;
    double rayZ = 0;
    String note;

    switch (c) {
        case 0 -> { // origin inside a box
            fixedBox(0, -10, -2, -6, 2);
            fixedBox(1, 0, -1, 2, 1);
            note = "[b]Case 1/4: origin inside a box[/b]\\n\\nExpected: box_000, t = 0\\n"
                    + "Bug: entry t is not clamped to 0, so t = -2";
        }
        case 1 -> { // parallel ray lying on a face
            rayZ = 1;
            fixedBox(0, 0, 1, 2, 3);
            fixedBox(1, 6, 0, 8, 2);
            note = "[b]Case 2/4: parallel ray on a box face[/b]\\n\\nExpected: box_000, t = 8\\n"
                    + "Bug: 0 * Infinity = NaN, box_000 is missed and box_001 wins";
        }
        case 2 -> { // two boxes at the same distance
            fixedBox(1, 0, -2, 3, 2); // added first on purpose
            fixedBox(0, 0, -1, 2, 1);
            note = "[b]Case 3/4: two boxes at the same t[/b]\\n\\nExpected: box_000, t = 8 (smaller id)\\n"
                    + "Bug: no tie-break, box_001 wins because it is tested first";
        }
        default -> { // parallel ray outside the slab
            fixedBox(0, 0, 1, 2, 3);
            note = "[b]Case 4/4: parallel ray outside a box[/b]\\n\\nExpected: miss\\n"
                    + "Bug: the parallel axis is skipped without checking, box_000 is reported";
        }
    }

    rays.put("ray_0", new Ray(-8, 0, rayZ, 1, 0, 0));
    nextBox = boxes.size();
    nextRay = 1;
    rebuildTree();
    return note + "\\n\\nClick the ray to see each step. Press Edge cases for the next case.";
}

static void fixedBox(int id, double x0, double z0, double x1, double z1) {
    boxes.add(new AABB(String.format("box_%03d", id), x0, -1, z0, x1, 1, z1));
}


    static void addRay() {
        if (rays.size() >= 50) return;
        double ox = -14, oy = rnd(5), oz = rnd(9);
        double tx = 10, ty = rnd(5), tz = rnd(9);
        if (!boxes.isEmpty() && rng.nextDouble() < 0.7) { // 70% of rays aim at a box
            AABB b = boxes.get(rng.nextInt(boxes.size()));
            tx = b.centerX();
            ty = b.centerY();
            tz = b.centerZ();
        }
        int n = 0;
        while (rays.containsKey("ray_" + n)) n++; // smallest free number
        rays.put("ray_" + n, new Ray(ox, oy, oz, tx - ox, ty - oy, tz - oz));
    }

    static String vec(double x, double y, double z) {
        return String.format(Locale.US, "[%f,%f,%f]", x, y, z);
    }

    // Median and SAH trees built fresh from the same boxes and queried with the same rays
    static String compareTrees(List<AABB> shown) {
        StringJoiner rows = new StringJoiner(",", "[", "]");
        for (BVHPicker.Strategy s : BVHPicker.Strategy.values()) {
            BVHPicker tree = new BVHPicker(shown, 16, s);
            long tests = 0;
            for (Ray r : rays.values()) tests += tree.pickFast(flat(r), T_MAX).testedPrimitives;
            rows.add(String.format(Locale.US, "{\"name\":\"%s\",\"nodes\":%d,\"cost\":%f,\"tests\":%f}",
                    s, tree.nodeCount(), tree.treeCost(), (double) tests / Math.max(1, rays.size())));
        }
        return rows.toString();
    }

    static void sendScene() { sendScene(null); }

    static void sendScene(String note) {
        List<AABB> shown = view();
        StringJoiner bs = new StringJoiner(",", "[", "]");
        for (AABB b : shown) {
            bs.add("{\"id\":\"" + b.id + "\",\"min\":" + vec(b.minX, b.minY, b.minZ)
                    + ",\"max\":" + vec(b.maxX, b.maxY, b.maxZ) + "}");
        }
        StringJoiner rs = new StringJoiner(",", "[", "]");
        rays.forEach((id, original) -> {
            Ray r = flat(original);
            // every intersection (drawing only), sorted by distance
            List<Map.Entry<String, Double>> hits = new ArrayList<>();
            for (AABB b : shown) {
                Double t = b.intersectRay(r, T_MAX);
                if (t != null) hits.add(Map.entry(b.id, t));
            }
            hits.sort(Map.Entry.comparingByValue());
            StringJoiner hs = new StringJoiner(",", "[", "]");
            for (var h : hits) {
                hs.add(String.format(Locale.US, "{\"id\":\"%s\",\"t\":%f}", h.getKey(), h.getValue()));
            }
            String first = bvh.pickFast(r, T_MAX).hitId;
            rs.add("{\"id\":\"" + id + "\",\"o\":" + vec(r.ox, r.oy, r.oz) + ",\"d\":" + vec(r.dx, r.dy, r.dz)
                    + ",\"first\":\"" + (first == null ? "-" : first) + "\",\"hits\":" + hs + "}");
        });
        send("{\"type\":\"scene\",\"dim\":" + dim + ",\"boxes\":" + bs + ",\"rays\":" + rs
                + ",\"strategy\":\"" + strategy + "\",\"trees\":" + compareTrees(shown)
                + (note == null ? "" : ",\"note\":\"" + note + "\"") + "}");
    }

    static void trace(String rayId, boolean brute) {
        Ray ray = flat(rays.get(rayId));
        List<String> steps = brute ? bvh.traceBrute(ray, T_MAX) : bvh.trace(ray, T_MAX);
        send("{\"type\":\"trace\",\"ray\":\"" + rayId + "\",\"brute\":" + brute
                + ",\"steps\":[" + String.join(",", steps) + "]}");
    }

    // Rebuild first, so the explained tree is the one used by the next queries
    static void build() {
        rebuildTree();
        StringJoiner steps = new StringJoiner(",", "[", "]");
        for (BVHPicker.BuildStep s : bvh.explainBuild()) {
            steps.add("{\"id\":\"" + s.id + "\",\"axis\":" + s.axis
                    + ",\"split\":" + String.format(Locale.US, "%f", s.split)
                    + ",\"min\":" + vec(s.bounds.minX, s.bounds.minY, s.bounds.minZ)
                    + ",\"max\":" + vec(s.bounds.maxX, s.bounds.maxY, s.bounds.maxZ)
                    + ",\"boxes\":" + ids(s.boxes) + ",\"left\":" + ids(s.left) + ",\"right\":" + ids(s.right)
                    + ",\"text\":\"" + s.text.replace("\n", "\\n") + "\"}");
        }
        send("{\"type\":\"build\",\"steps\":" + steps + "}");
    }

    static String ids(List<AABB> list) {
        StringJoiner j = new StringJoiner(",", "[", "]");
        if (list != null) for (AABB b : list) j.add("\"" + b.id + "\"");
        return j.toString();
    }

    // Timing: same boxes and same rays for both methods
    static void bench(int maxBoxes, int nRays) {
        maxBoxes = Math.max(8, Math.min(maxBoxes, 100000));
        nRays = Math.max(1, Math.min(nRays, 2000));
        StringJoiner rows = new StringJoiner(",", "[", "]");
        for (int n : new int[]{maxBoxes / 8, maxBoxes / 4, maxBoxes / 2, maxBoxes}) {
            Random r = new Random(7);
            double half = 2 * Math.cbrt(n); // keep density roughly constant
            List<AABB> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                double x = (r.nextDouble() * 2 - 1) * half, y = (r.nextDouble() * 2 - 1) * half,
                        z = (r.nextDouble() * 2 - 1) * half;
                list.add(new AABB("b" + i, x, y, z, x + 1, y + 1, z + 1));
            }
            Ray[] test = new Ray[nRays];
            for (int i = 0; i < nRays; i++) {
                AABB target = list.get(r.nextInt(n));
                double o = -half - 5;
                double oy = (r.nextDouble() * 2 - 1) * half, oz = (r.nextDouble() * 2 - 1) * half;
                test[i] = new Ray(o, oy, oz, target.centerX() - o, target.centerY() - oy, target.centerZ() - oz);
            }
            double max = 4 * half + 10;
            long t0 = System.nanoTime();
            BVHPicker tree = new BVHPicker(list, 16);
            double buildMs = (System.nanoTime() - t0) / 1e6;
            double bruteMs = Double.MAX_VALUE, bvhMs = Double.MAX_VALUE;
            for (int rep = 0; rep < 5; rep++) { // keep the fastest run; early runs are warm-up
                t0 = System.nanoTime();
                for (Ray ray : test) oracle.pickFast(list, ray, max);
                bruteMs = Math.min(bruteMs, (System.nanoTime() - t0) / 1e6);
                t0 = System.nanoTime();
                for (Ray ray : test) tree.pickFast(ray, max);
                bvhMs = Math.min(bvhMs, (System.nanoTime() - t0) / 1e6);
            }
            long tests = 0;
            int wrong = 0;
            for (Ray ray : test) {
                PickingResult a = tree.pickFast(ray, max), b = oracle.pickFast(list, ray, max);
                tests += a.testedPrimitives;
                if (!Objects.equals(a.hitId, b.hitId)) wrong++;
            }
            rows.add(String.format(Locale.US,
                    "{\"n\":%d,\"r\":%d,\"build\":%f,\"brute\":%f,\"bvh\":%f,\"tests\":%f,\"nodes\":%d,\"wrong\":%d}",
                    n, nRays, buildMs, bruteMs, bvhMs, (double) tests / nRays, tree.nodeCount(), wrong));
        }
        send("{\"type\":\"bench\",\"rows\":" + rows + "}");
    }
}
