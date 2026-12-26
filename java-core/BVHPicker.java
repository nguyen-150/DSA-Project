// Cây phân cấp hộp bao (BVH): gom các hộp gần nhau vào từng "thùng" (Node) để khi bắn tia,
// nếu tia không chạm thùng lớn thì bỏ qua cả nhánh bên trong (thay vì thử hết N hộp).
// 4 phần: (1) cấu trúc & bảng tra O(1), (2) dựng cây MEDIAN/SAH, (3) duyệt gần->xa, (4) cập nhật động.
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class BVHPicker {
    /** Dung sai hòa dùng chung với BruteForcePicker để cả hai luôn chọn cùng id khi t xấp xỉ nhau. */
    private static final double EPS = BruteForcePicker.TIE_EPS;
    private static final int LEAF_MAX_SIZE = 4;
    private static final int LEAF_OVERFLOW_LIMIT = 4 * LEAF_MAX_SIZE;
    private static final int SAH_BINS = 16;

    /** Cách chia nút khi dựng cây: median theo trục trải rộng nhất, hoặc SAH (binned, 16 bin). */
    public enum Strategy { MEDIAN, SAH }

    private static class Node {
        AABB bounds;
        double builtArea;   // diện tích bề mặt của bounds lúc dựng cây (để phát hiện hộp cha "phình")
        Node parent;
        Node left;
        Node right;
        List<AABB> boxes;

        boolean isLeaf() {
            return left == null && right == null;
        }
    }
// 3 sổ tra nhanh để sửa/xóa/di chuyển hộp không phải duyệt lại từ gốc:
// - allBoxes: danh sách phẳng mọi hộp
// - indexByBoxId: biết ngay hộp đang đứng ở vị trí nào trong allBoxes
// - leafByBoxId: biết ngay hộp đang nằm ở ngăn lá nào (O(1))
    private final List<AABB> allBoxes = new ArrayList<>();
    private final Map<String, Integer> indexByBoxId = new HashMap<>();
    private final Map<String, Node> leafByBoxId = new HashMap<>();
    private final int rebuildThreshold;
    private final Strategy strategy;
    /** Rebuild khi diện tích một nút trên đường refit lớn hơn inflationLimit lần diện tích lúc dựng. Vô cực = tắt. */
    private final double inflationLimit;

    private Node root;
    private int dirtyOps = 0;
    private int rebuildCount = 0;
    private boolean inflationRebuildNeeded = false;

    public BVHPicker(List<AABB> initialBoxes, int rebuildThreshold) {
        this(initialBoxes, rebuildThreshold, Strategy.MEDIAN, Double.POSITIVE_INFINITY);
    }

    public BVHPicker(List<AABB> initialBoxes, int rebuildThreshold, Strategy strategy) {
        this(initialBoxes, rebuildThreshold, strategy, Double.POSITIVE_INFINITY);
    }

    /**
     * @param rebuildThreshold số thao tác cập nhật tối đa trước khi bắt buộc rebuild
     * @param strategy         cách chia nút (MEDIAN hoặc SAH)
     * @param inflationLimit   rebuild sớm khi hộp cha phình quá ngưỡng này (ví dụ 2.0); Infinity để tắt
     */
    public BVHPicker(List<AABB> initialBoxes, int rebuildThreshold, Strategy strategy, double inflationLimit) {
        this.rebuildThreshold = Math.max(1, rebuildThreshold);
        this.strategy = (strategy == null) ? Strategy.MEDIAN : strategy;
        this.inflationLimit = inflationLimit;
        if (initialBoxes != null) {
            for (int i = 0; i < initialBoxes.size(); i++) {
                AABB b = initialBoxes.get(i);
                this.allBoxes.add(b);
                this.indexByBoxId.put(b.id, i);
            }
        }
        rebuildInternal();
    }

    public void rebuild() {
        rebuildInternal();
    }

    private void rebuildInternal() {
        leafByBoxId.clear();
        dirtyOps = 0;
        inflationRebuildNeeded = false;
        rebuildCount++;
        if (allBoxes.isEmpty()) {
            root = null;
            return;
        }
        root = buildRecursive(new ArrayList<>(allBoxes), null);
    }

    public int size() {
        return allBoxes.size();
    }

    public List<AABB> getBoxes() {
        return new ArrayList<>(allBoxes);
    }
// Dựng cây từ trên xuống (tối đa LEAF_MAX_SIZE hộp/lá):
// - MEDIAN: cắt đôi theo trục trải rộng nhất -> cân bằng nhanh.
// - SAH (16 bin): thử 15 điểm cắt/trục, chọn chỗ có (diện tích * số hộp) nhỏ nhất -> ít chồng lấn hơn.
    private Node buildRecursive(List<AABB> subset, Node parent) {
        Node node = new Node();
        node.parent = parent;
        node.bounds = computeBounds("bvh_node", subset);
        node.builtArea = node.bounds.surfaceArea();

        if (subset.size() <= LEAF_MAX_SIZE) {
            node.boxes = new ArrayList<>(subset);
            for (AABB b : node.boxes) {
                leafByBoxId.put(b.id, node);
            }
            return node;
        }

        AABB centroidBounds = computeCentroidBounds(subset);
        double extX = centroidBounds.maxX - centroidBounds.minX;
        double extY = centroidBounds.maxY - centroidBounds.minY;
        double extZ = centroidBounds.maxZ - centroidBounds.minZ;

        if (strategy == Strategy.SAH) {
            List<List<AABB>> parts = splitSah(subset, centroidBounds, null, null);
            if (parts != null) {
                node.left = buildRecursive(parts.get(0), node);
                node.right = buildRecursive(parts.get(1), node);
                return node;
            }
            // suy biến (mọi tâm trùng nhau): rơi về chia median bên dưới
        }

        Comparator<AABB> cmp;
        if (extX >= extY && extX >= extZ) {
            cmp = Comparator.comparingDouble(AABB::centerX).thenComparing(a -> a.id);
        } else if (extY >= extX && extY >= extZ) {
            cmp = Comparator.comparingDouble(AABB::centerY).thenComparing(a -> a.id);
        } else {
            cmp = Comparator.comparingDouble(AABB::centerZ).thenComparing(a -> a.id);
        }

        subset.sort(cmp);
        int mid = subset.size() / 2;
        List<AABB> leftList = subset.subList(0, mid);
        List<AABB> rightList = subset.subList(mid, subset.size());

        if (leftList.isEmpty() || rightList.isEmpty()) {
            node.boxes = new ArrayList<>(subset);
            for (AABB b : node.boxes) {
                leafByBoxId.put(b.id, node);
            }
            return node;
        }

        node.left = buildRecursive(leftList, node);
        node.right = buildRecursive(rightList, node);
        return node;
    }

    private static double axisLo(AABB b, int axis) { return axis == 0 ? b.minX : (axis == 1 ? b.minY : b.minZ); }
    private static double axisHi(AABB b, int axis) { return axis == 0 ? b.maxX : (axis == 1 ? b.maxY : b.maxZ); }
    private static double axisCenter(AABB b, int axis) { return axis == 0 ? b.centerX() : (axis == 1 ? b.centerY() : b.centerZ()); }

    private static double area(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        double dx = maxX - minX, dy = maxY - minY, dz = maxZ - minZ;
        return 2.0 * (dx * dy + dy * dz + dz * dx);
    }

    /**
     * Chia nút theo Surface Area Heuristic (binned): với mỗi trục, xếp các tâm hộp vào SAH_BINS bin,
     * quét hai chiều để tính cost = SA(trái)*N(trái) + SA(phải)*N(phải), chọn (trục, vị trí cắt) rẻ nhất.
     * Trả về null nếu không có vị trí cắt hợp lệ (mọi tâm trùng nhau trên cả ba trục).
     */
    // log và chosen chỉ dùng cho demo giải thích từng bước (null khi dựng cây bình thường)
    private List<List<AABB>> splitSah(List<AABB> subset, AABB centroidBounds, StringBuilder log, int[] chosen) {
        double bestCost = Double.POSITIVE_INFINITY;
        int bestAxis = -1;
        int bestBin = -1;

        for (int axis = 0; axis < 3; axis++) {
            double lo = axisLo(centroidBounds, axis);
            double ext = axisHi(centroidBounds, axis) - lo;
            if (ext <= 0.0) {
                continue;
            }

            int[] cnt = new int[SAH_BINS];
            double[][] bb = new double[SAH_BINS][6];
            for (double[] r : bb) {
                r[0] = r[1] = r[2] = Double.POSITIVE_INFINITY;
                r[3] = r[4] = r[5] = Double.NEGATIVE_INFINITY;
            }
            for (AABB b : subset) {
                int bin = (int) (SAH_BINS * (axisCenter(b, axis) - lo) / ext);
                if (bin >= SAH_BINS) bin = SAH_BINS - 1;
                cnt[bin]++;
                double[] r = bb[bin];
                r[0] = Math.min(r[0], b.minX); r[1] = Math.min(r[1], b.minY); r[2] = Math.min(r[2], b.minZ);
                r[3] = Math.max(r[3], b.maxX); r[4] = Math.max(r[4], b.maxY); r[5] = Math.max(r[5], b.maxZ);
            }

            double[] leftArea = new double[SAH_BINS];
            int[] leftCnt = new int[SAH_BINS];
            double[] acc = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY,
                    Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
            int running = 0;
            for (int i = 0; i < SAH_BINS - 1; i++) {
                if (cnt[i] > 0) {
                    double[] r = bb[i];
                    for (int k = 0; k < 3; k++) acc[k] = Math.min(acc[k], r[k]);
                    for (int k = 3; k < 6; k++) acc[k] = Math.max(acc[k], r[k]);
                    running += cnt[i];
                }
                leftCnt[i] = running;
                leftArea[i] = running > 0 ? area(acc[0], acc[1], acc[2], acc[3], acc[4], acc[5]) : 0.0;
            }

            double[] accR = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY,
                    Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
            int runningR = 0;
            List<String> lines = new ArrayList<>();
            int lastLeft = -1;
            for (int i = SAH_BINS - 1; i >= 1; i--) {
                if (cnt[i] > 0) {
                    double[] r = bb[i];
                    for (int k = 0; k < 3; k++) accR[k] = Math.min(accR[k], r[k]);
                    for (int k = 3; k < 6; k++) accR[k] = Math.max(accR[k], r[k]);
                    runningR += cnt[i];
                }
                // cắt giữa bin i-1 và bin i: trái = bin 0..i-1, phải = bin i..cuối
                int nL = leftCnt[i - 1];
                if (nL == 0 || runningR == 0) {
                    continue;
                }
                double rightArea = area(accR[0], accR[1], accR[2], accR[3], accR[4], accR[5]);
                double cost = leftArea[i - 1] * nL + rightArea * runningR;
                if (log != null && nL != lastLeft) {   // các bin trống cho cùng một cách chia, chỉ ghi một lần
                    lines.add(0, "xyz".charAt(axis) + " " + nL + "|" + runningR + ": " + num(leftArea[i - 1]) + "*" + nL
                            + " + " + num(rightArea) + "*" + runningR + " = " + num(cost));
                    lastLeft = nL;
                }
                if (cost < bestCost) {
                    bestCost = cost;
                    bestAxis = axis;
                    bestBin = i - 1;
                }
            }
            if (log != null) {
                for (String line : lines) log.append(line).append('\n');
            }
        }

        if (bestAxis < 0) {
            return null;
        }

        double lo = axisLo(centroidBounds, bestAxis);
        double ext = axisHi(centroidBounds, bestAxis) - lo;
        List<AABB> left = new ArrayList<>();
        List<AABB> right = new ArrayList<>();
        for (AABB b : subset) {
            int bin = (int) (SAH_BINS * (axisCenter(b, bestAxis) - lo) / ext);
            if (bin >= SAH_BINS) bin = SAH_BINS - 1;
            if (bin <= bestBin) left.add(b); else right.add(b);
        }
        if (left.isEmpty() || right.isEmpty()) {
            return null;
        }
        if (chosen != null) {
            chosen[0] = bestAxis;
            chosen[1] = bestBin;
        }
        List<List<AABB>> out = new ArrayList<>(2);
        out.add(left);
        out.add(right);
        return out;
    }

    // ---------------------------------------------------------------- thống kê chất lượng cây

    public Strategy getStrategy() { return strategy; }

    /** Số lần dựng lại toàn bộ cây (tính cả lần dựng đầu tiên). */
    public int getRebuildCount() { return rebuildCount; }

    public int maxDepth() { return depthOf(root); }

    private static int depthOf(Node n) {
        if (n == null) return 0;
        if (n.isLeaf()) return 1;
        return 1 + Math.max(depthOf(n.left), depthOf(n.right));
    }

    public int nodeCount() { return countNodes(root); }

    private static int countNodes(Node n) {
        if (n == null) return 0;
        return 1 + countNodes(n.left) + countNodes(n.right);
    }

    /**
     * Chi phí SAH kỳ vọng của cây (càng nhỏ càng tốt): tổng SA(nút)/SA(gốc) cho nút trong (chi phí duyệt = 1)
     * cộng SA(lá)/SA(gốc) * số hộp trong lá (chi phí giao = 1). Dùng để so chất lượng cây sau refit và sau rebuild.
     */
    public double treeCost() {
        if (root == null) return 0.0;
        double rootArea = root.bounds.surfaceArea();
        if (rootArea <= 0.0) return 0.0;
        return costOf(root) / rootArea;
    }

    private static double costOf(Node n) {
        if (n == null) return 0.0;
        double a = n.bounds.surfaceArea();
        if (n.isLeaf()) {
            return a * (n.boxes == null ? 0 : n.boxes.size());
        }
        return a + costOf(n.left) + costOf(n.right);
    }
// Cập nhật động theo kiểu lai (hybrid):
// - Refit: sửa hộp bao từ lá lên gốc nhưng giữ nguyên cấu trúc cây -> chỉ hợp khi hộp dịch chuyển nhẹ.
// - Rebuild: dựng lại từ đầu khi vượt ngưỡng thao tác, lá quá đầy, hoặc hộp cha "phình" > inflationLimit lần.
    public void addBox(AABB box) {
        removeBoxInternal(box.id, false);
        indexByBoxId.put(box.id, allBoxes.size());
        allBoxes.add(box);
        dirtyOps++;

        if (root == null || dirtyOps >= rebuildThreshold) {
            rebuild();
            return;
        }

        Node targetLeaf = findBestLeafForInsert(root, box);
        targetLeaf.boxes.add(box);
        leafByBoxId.put(box.id, targetLeaf);
        refitUpward(targetLeaf);
        if (targetLeaf.boxes.size() > LEAF_OVERFLOW_LIMIT && Double.isFinite(inflationLimit)) {
            inflationRebuildNeeded = true;   // lá quá đầy: cây đã xuống cấp
        }
        if (inflationRebuildNeeded) {
            rebuild();
        }
    }

    public boolean removeBox(String boxId) {
        boolean removed = removeBoxInternal(boxId, true);
        if (removed) {
            dirtyOps++;
            if (dirtyOps >= rebuildThreshold || inflationRebuildNeeded) {
                rebuild();
            }
        }
        return removed;
    }

    public boolean moveBox(String boxId, double newMinX, double newMinY, double newMinZ,
                           double newMaxX, double newMaxY, double newMaxZ) {
        Integer idx = indexByBoxId.get(boxId);
        if (idx == null) {
            return false;
        }
        AABB updated = new AABB(boxId, newMinX, newMinY, newMinZ, newMaxX, newMaxY, newMaxZ);
        allBoxes.set(idx, updated);
        dirtyOps++;

        if (dirtyOps >= rebuildThreshold) {
            rebuild();
            return true;
        }

        Node leaf = leafByBoxId.get(boxId);
        if (leaf != null) {
            replaceBoxInLeaf(leaf, updated);
            refitUpward(leaf);
            if (inflationRebuildNeeded) {
                rebuild();
            }
        } else {
            rebuild();
        }
        return true;
    }

    private boolean removeBoxInternal(String boxId, boolean doRefit) {
        Integer idxObj = indexByBoxId.remove(boxId);
        if (idxObj == null) {
            return false;
        }
        int idx = idxObj;
        int lastIdx = allBoxes.size() - 1;
        if (idx != lastIdx) {
            AABB lastBox = allBoxes.get(lastIdx);
            allBoxes.set(idx, lastBox);
            indexByBoxId.put(lastBox.id, idx);
        }
        allBoxes.remove(lastIdx);

        Node leaf = leafByBoxId.remove(boxId);
        if (leaf != null && leaf.boxes != null) {
            leaf.boxes.removeIf(b -> b.id.equals(boxId));
            if (doRefit) {
                refitUpward(leaf);
            }
        }
        return true;
    }

    private void replaceBoxInLeaf(Node leaf, AABB updated) {
        for (int i = 0; i < leaf.boxes.size(); i++) {
            if (leaf.boxes.get(i).id.equals(updated.id)) {
                leaf.boxes.set(i, updated);
                return;
            }
        }
        leaf.boxes.add(updated);
    }

    private Node findBestLeafForInsert(Node curr, AABB box) {
        if (curr.isLeaf()) {
            return curr;
        }
        double leftCost = unionSurfaceArea(curr.left.bounds, box);
        double rightCost = unionSurfaceArea(curr.right.bounds, box);
        return (leftCost <= rightCost) ? findBestLeafForInsert(curr.left, box) : findBestLeafForInsert(curr.right, box);
    }

    private static double unionSurfaceArea(AABB a, AABB b) {
        double dx = Math.max(a.maxX, b.maxX) - Math.min(a.minX, b.minX);
        double dy = Math.max(a.maxY, b.maxY) - Math.min(a.minY, b.minY);
        double dz = Math.max(a.maxZ, b.maxZ) - Math.min(a.minZ, b.minZ);
        return 2.0 * (dx * dy + dy * dz + dz * dx);
    }

    private void refitUpward(Node start) {
        Node curr = start;
        while (curr != null) {
            if (curr.isLeaf()) {
                if (curr.boxes != null && !curr.boxes.isEmpty()) {
                    curr.bounds = computeBounds("leaf", curr.boxes);
                }
            } else {
                AABB lb = curr.left != null ? curr.left.bounds : null;
                AABB rb = curr.right != null ? curr.right.bounds : null;
                if (lb != null && rb != null) {
                    curr.bounds = AABB.union("bvh_node", lb, rb);
                } else if (lb != null) {
                    curr.bounds = lb;
                } else if (rb != null) {
                    curr.bounds = rb;
                }
            }
            if (Double.isFinite(inflationLimit) && curr.builtArea > 1e-12
                    && curr.bounds.surfaceArea() > inflationLimit * curr.builtArea) {
                inflationRebuildNeeded = true;   // hộp cha phình quá ngưỡng so với lúc dựng
            }
            curr = curr.parent;
        }
    }
// Phần truy vấn: chia 2 lớp (hàm gọi ngoài + duyệt cây đệ quy), mỗi lớp có bản Fast (đo tốc độ công bằng,
// không cấp phát/ghi sổ ở đường nóng) và bản Trace (ghi vết để xuất JSON/tô màu).
// Bản gọi ngoài nhanh: chỉ tính kết quả để đo hiệu năng, không lưu danh sách hộp đã thử/bỏ qua.
    public PickingResult pickFast(Ray ray, double tMax) {
        long startNs = System.nanoTime();

        FastState state = new FastState();
        if (root != null && tMax >= 0.0) {
            double invDx = ray.invDx;
            double invDy = ray.invDy;
            double invDz = ray.invDz;
            double rootEnter = intersectSlab(root.bounds, ray.ox, ray.oy, ray.oz, invDx, invDy, invDz, tMax);
            if (!Double.isNaN(rootEnter)) {
                traverseFast(root, ray, invDx, invDy, invDz, tMax, state);
            } else {
                state.testedNodes = 1;
            }
        }

        long elapsedNs = System.nanoTime() - startNs;
        double finalT = (state.bestId == null) ? -1.0 : state.bestT;
        int culledBoxes = Math.max(0, allBoxes.size() - state.testedPrimitives);

        return new PickingResult(
                "BVH_FrontToBack_Fast",
                state.bestId,
                finalT,
                state.testedNodes,
                state.testedPrimitives,
                culledBoxes,
                List.of(),
                List.of(),
                elapsedNs / 1_000_000.0,
                true
        );
    }
// Bản gọi ngoài có ghi vết: lưu danh sách hộp đã thử/bỏ qua để xuất JSON/tô màu và có thể so với oracle.
    public PickingResult pick(Ray ray, double tMax, BruteForcePicker oracle) {
        long startNs = System.nanoTime();

        TraceState state = new TraceState();
        if (root != null && tMax >= 0.0) {
            double invDx = ray.invDx;
            double invDy = ray.invDy;
            double invDz = ray.invDz;
            double rootEnter = intersectSlab(root.bounds, ray.ox, ray.oy, ray.oz, invDx, invDy, invDz, tMax);
            if (!Double.isNaN(rootEnter)) {
                traverseTrace(root, ray, invDx, invDy, invDz, tMax, state);
            } else {
                state.testedNodes = 1;
            }
        }

        long elapsedNs = System.nanoTime() - startNs;
        double finalT = (state.bestId == null) ? -1.0 : state.bestT;

        Set<String> testedSet = new HashSet<>(state.testedBoxIds);
        List<String> skippedIds = new ArrayList<>(Math.max(0, allBoxes.size() - testedSet.size()));
        for (AABB b : allBoxes) {
            if (!testedSet.contains(b.id)) {
                skippedIds.add(b.id);
            }
        }
        int culledBoxes = skippedIds.size();

        boolean matches = true;
        if (oracle != null) {
            PickingResult ref = oracle.pick(allBoxes, ray, tMax);
            boolean sameHit = (state.bestId == null && ref.hitId == null)
                    || (state.bestId != null && state.bestId.equals(ref.hitId));
            boolean sameT = (state.bestId == null && ref.hitId == null)
                    || (Math.abs(state.bestT - ref.t) <= 1e-5);
            matches = sameHit && sameT;
        }

        return new PickingResult(
                "BVH_FrontToBack",
                state.bestId,
                finalT,
                state.testedNodes,
                state.testedPrimitives,
                culledBoxes,
                state.testedBoxIds,
                skippedIds,
                elapsedNs / 1_000_000.0,
                matches
        );
    }

    private static class FastState {
        String bestId = null;
        double bestT = Double.POSITIVE_INFINITY;
        int testedNodes = 0;
        int testedPrimitives = 0;
    }

    private static class TraceState extends FastState {
        final List<String> testedBoxIds = new ArrayList<>();
    }
// Bản duyệt cây nhanh: duyệt nhánh gần trước, cắt nhánh xa hơn bestT + EPS (dùng <= để giữ luật hòa;
// nếu khoảng cách lệch trong EPS thì ưu tiên id nhỏ hơn theo thứ tự từ điển, đồng bộ BruteForcePicker).
    private void traverseFast(Node node, Ray ray, double invDx, double invDy, double invDz,
                              double tMax, FastState state) {
        state.testedNodes++;

        if (node.isLeaf()) {
            List<AABB> leafBoxes = node.boxes;
            for (int i = 0, n = leafBoxes.size(); i < n; i++) {
                AABB box = leafBoxes.get(i);
                state.testedPrimitives++;
                double limit = Math.min(tMax, state.bestT + EPS);
                double hitT = intersectSlab(box, ray.ox, ray.oy, ray.oz, invDx, invDy, invDz, limit);
                if (!Double.isNaN(hitT)) {
                    if (hitT < state.bestT - EPS) {
                        state.bestT = hitT;
                        state.bestId = box.id;
                    } else if (Math.abs(hitT - state.bestT) <= EPS
                            && state.bestId != null
                            && box.id.compareTo(state.bestId) < 0) {
                        state.bestId = box.id;
                    }
                }
            }
            return;
        }

        double limit = Math.min(tMax, state.bestT + EPS);
        double leftT = (node.left != null)
                ? intersectSlab(node.left.bounds, ray.ox, ray.oy, ray.oz, invDx, invDy, invDz, limit)
                : Double.NaN;
        double rightT = (node.right != null)
                ? intersectSlab(node.right.bounds, ray.ox, ray.oy, ray.oz, invDx, invDy, invDz, limit)
                : Double.NaN;

        boolean hitLeft = !Double.isNaN(leftT);
        boolean hitRight = !Double.isNaN(rightT);

        if (hitLeft && hitRight) {
            if (leftT <= rightT) {
                traverseFast(node.left, ray, invDx, invDy, invDz, tMax, state);
                if (rightT <= state.bestT + EPS) {
                    traverseFast(node.right, ray, invDx, invDy, invDz, tMax, state);
                }
            } else {
                traverseFast(node.right, ray, invDx, invDy, invDz, tMax, state);
                if (leftT <= state.bestT + EPS) {
                    traverseFast(node.left, ray, invDx, invDy, invDz, tMax, state);
                }
            }
        } else if (hitLeft) {
            traverseFast(node.left, ray, invDx, invDy, invDz, tMax, state);
        } else if (hitRight) {
            traverseFast(node.right, ray, invDx, invDy, invDz, tMax, state);
        }
    }
// Bản duyệt cây có ghi vết: logic cắt tỉa y hệt traverseFast, chỉ thêm bước ghi id hộp vào testedBoxIds.
    private void traverseTrace(Node node, Ray ray, double invDx, double invDy, double invDz,
                               double tMax, TraceState state) {
        state.testedNodes++;

        if (node.isLeaf()) {
            List<AABB> leafBoxes = node.boxes;
            for (int i = 0, n = leafBoxes.size(); i < n; i++) {
                AABB box = leafBoxes.get(i);
                state.testedPrimitives++;
                state.testedBoxIds.add(box.id);
                double limit = Math.min(tMax, state.bestT + EPS);
                double hitT = intersectSlab(box, ray.ox, ray.oy, ray.oz, invDx, invDy, invDz, limit);
                if (!Double.isNaN(hitT)) {
                    if (hitT < state.bestT - EPS) {
                        state.bestT = hitT;
                        state.bestId = box.id;
                    } else if (Math.abs(hitT - state.bestT) <= EPS
                            && state.bestId != null
                            && box.id.compareTo(state.bestId) < 0) {
                        state.bestId = box.id;
                    }
                }
            }
            return;
        }

        double limit = Math.min(tMax, state.bestT + EPS);
        double leftT = (node.left != null)
                ? intersectSlab(node.left.bounds, ray.ox, ray.oy, ray.oz, invDx, invDy, invDz, limit)
                : Double.NaN;
        double rightT = (node.right != null)
                ? intersectSlab(node.right.bounds, ray.ox, ray.oy, ray.oz, invDx, invDy, invDz, limit)
                : Double.NaN;

        boolean hitLeft = !Double.isNaN(leftT);
        boolean hitRight = !Double.isNaN(rightT);

        if (hitLeft && hitRight) {
            if (leftT <= rightT) {
                traverseTrace(node.left, ray, invDx, invDy, invDz, tMax, state);
                if (rightT <= state.bestT + EPS) {
                    traverseTrace(node.right, ray, invDx, invDy, invDz, tMax, state);
                }
            } else {
                traverseTrace(node.right, ray, invDx, invDy, invDz, tMax, state);
                if (leftT <= state.bestT + EPS) {
                    traverseTrace(node.left, ray, invDx, invDy, invDz, tMax, state);
                }
            }
        } else if (hitLeft) {
            traverseTrace(node.left, ray, invDx, invDy, invDz, tMax, state);
        } else if (hitRight) {
            traverseTrace(node.right, ray, invDx, invDy, invDz, tMax, state);
        }
    }

    /**
     * Giao tia-AABB bằng phương pháp slab. Trả về t vào hộp (>= 0) hoặc NaN nếu trượt / vượt limit.
     * Trục có hướng bằng 0 (invD = +Infinity) được xử lý riêng: tia chỉ có thể giao nếu gốc nằm trong
     * [min, max] của trục đó (biên đóng, khớp BruteForcePicker). Không được tính (min - o) * Infinity vì
     * khi min == o kết quả là 0 * Infinity = NaN và tia nằm đúng trên mặt hộp sẽ bị báo trượt.
     */
    private static double intersectSlab(AABB b, double ox, double oy, double oz,
                                        double invDx, double invDy, double invDz, double limit) {
        double tmin = 0.0;
        double tmax = Double.POSITIVE_INFINITY;

        if (Double.isInfinite(invDx)) {
            if (ox < b.minX || ox > b.maxX) return Double.NaN;
        } else {
            double t1 = (b.minX - ox) * invDx;
            double t2 = (b.maxX - ox) * invDx;
            double lo = Math.min(t1, t2), hi = Math.max(t1, t2);
            if (lo > tmin) tmin = lo;
            if (hi < tmax) tmax = hi;
        }

        if (Double.isInfinite(invDy)) {
            if (oy < b.minY || oy > b.maxY) return Double.NaN;
        } else {
            double t1 = (b.minY - oy) * invDy;
            double t2 = (b.maxY - oy) * invDy;
            double lo = Math.min(t1, t2), hi = Math.max(t1, t2);
            if (lo > tmin) tmin = lo;
            if (hi < tmax) tmax = hi;
        }

        if (Double.isInfinite(invDz)) {
            if (oz < b.minZ || oz > b.maxZ) return Double.NaN;
        } else {
            double t1 = (b.minZ - oz) * invDz;
            double t2 = (b.maxZ - oz) * invDz;
            double lo = Math.min(t1, t2), hi = Math.max(t1, t2);
            if (lo > tmin) tmin = lo;
            if (hi < tmax) tmax = hi;
        }

        if (tmax < tmin || tmin > limit) {
            return Double.NaN;
        }
        return tmin;
    }

    private static AABB computeBounds(String id, List<AABB> list) {
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (AABB b : list) {
            if (b.minX < minX) minX = b.minX;
            if (b.minY < minY) minY = b.minY;
            if (b.minZ < minZ) minZ = b.minZ;
            if (b.maxX > maxX) maxX = b.maxX;
            if (b.maxY > maxY) maxY = b.maxY;
            if (b.maxZ > maxZ) maxZ = b.maxZ;
        }
        return new AABB(id, minX, minY, minZ, maxX, maxY, maxZ);
    }

    private static AABB computeCentroidBounds(List<AABB> list) {
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (AABB b : list) {
            double cx = b.centerX(), cy = b.centerY(), cz = b.centerZ();
            if (cx < minX) minX = cx;
            if (cy < minY) minY = cy;
            if (cz < minZ) minZ = cz;
            if (cx > maxX) maxX = cx;
            if (cy > maxY) maxY = cy;
            if (cz > maxZ) maxZ = cz;
        }
        return new AABB("centroids", minX, minY, minZ, maxX, maxY, maxZ);
    }
    // Paste INSIDE class BVHPicker, right before the last closing brace.
    // ===== DEMO: record each tree traversal step (not for timing) =====
    // ---------------------------------------------------------------- giải thích dựng cây (cho demo)

    /**
     * Đi qua cây vừa dựng (đúng thứ tự đệ quy) và ghi lại công thức đã thế số ở từng nút.
     * Chỉ đọc cây, không đổi gì. Chỉ đúng cho cây MEDIAN mới dựng (chưa refit).
     */
    public List<BuildStep> explainBuild() {
        List<BuildStep> steps = new ArrayList<>();
        if (root != null) explain(root, "root", 0, steps);
        return steps;
    }

    public static class BuildStep {
        public String id, text;
        public AABB bounds;
        public int depth, axis = -1;          // axis = -1 nghĩa là lá
        public double split;                  // chỉ để vẽ mặt phẳng chia
        public List<AABB> boxes, left, right;
    }

    private static void collect(Node n, List<AABB> out) {
        if (n.isLeaf()) {
            out.addAll(n.boxes);
        } else {
            collect(n.left, out);
            collect(n.right, out);
        }
    }

    private static String num(double v) {
        return String.format(java.util.Locale.US, "%.3f", v);
    }

    /** "min(a, b, ...) = kết quả" với giá trị của từng hộp. */
    private static String fold(String op, List<AABB> boxes, java.util.function.ToDoubleFunction<AABB> value, double result) {
        java.util.StringJoiner j = new java.util.StringJoiner(", ", op + "(", ")");
        for (AABB b : boxes) j.add(num(value.applyAsDouble(b)));
        return j + " = " + num(result);
    }

    private void explain(Node node, String name, int depth, List<BuildStep> steps) {
        List<AABB> list = new ArrayList<>();
        collect(node, list);
        list.sort(Comparator.comparing((AABB a) -> a.id));
        AABB bb = node.bounds;
        int n = list.size();

        BuildStep s = new BuildStep();
        s.id = name;
        s.depth = depth;
        s.bounds = bb;
        s.boxes = list;

        StringBuilder t = new StringBuilder();
        t.append("Node ").append(name).append(", depth ").append(depth).append(", n = ").append(n).append(" boxes\n");
        t.append("Boxes (in this order below): ");
        for (AABB b : list) t.append(b.id.replace("box_", "")).append(' ');

        t.append("\n\n1) Bounds = min of mins, max of maxes\n");
        t.append("min.x = ").append(fold("min", list, b -> b.minX, bb.minX)).append('\n');
        t.append("min.y = ").append(fold("min", list, b -> b.minY, bb.minY)).append('\n');
        t.append("min.z = ").append(fold("min", list, b -> b.minZ, bb.minZ)).append('\n');
        t.append("max.x = ").append(fold("max", list, b -> b.maxX, bb.maxX)).append('\n');
        t.append("max.y = ").append(fold("max", list, b -> b.maxY, bb.maxY)).append('\n');
        t.append("max.z = ").append(fold("max", list, b -> b.maxZ, bb.maxZ)).append('\n');

        if (node.isLeaf()) {
            t.append("\n2) n = ").append(n).append(" <= ").append(LEAF_MAX_SIZE).append(" -> LEAF, stop splitting");
            s.text = t.toString();
            steps.add(s);
            return;
        }

        t.append("\n2) n = ").append(n).append(" > ").append(LEAF_MAX_SIZE).append(" -> split\n");
        t.append("center = (min + max) / 2\n");
        for (AABB b : list) {
            t.append(b.id.replace("box_", "")).append(": x=(").append(num(b.minX)).append(" + ").append(num(b.maxX))
                    .append(")/2=").append(num(b.centerX()))
                    .append(", y=(").append(num(b.minY)).append(" + ").append(num(b.maxY))
                    .append(")/2=").append(num(b.centerY()))
                    .append(", z=(").append(num(b.minZ)).append(" + ").append(num(b.maxZ))
                    .append(")/2=").append(num(b.centerZ())).append('\n');
        }

        AABB c = computeCentroidBounds(list);
        if (strategy == Strategy.SAH) {
            StringBuilder costs = new StringBuilder();
            int[] chosen = new int[2];
            List<List<AABB>> parts = splitSah(list, c, costs, chosen);
            if (parts != null) {   // null: mọi tâm trùng nhau, cây thật cũng chia median
                explainSah(s, t, c, parts, costs, chosen);
                steps.add(s);
                explain(node.left, name + "L", depth + 1, steps);
                explain(node.right, name + "R", depth + 1, steps);
                return;
            }
        }
        double ex = c.maxX - c.minX, ey = c.maxY - c.minY, ez = c.maxZ - c.minZ;
        s.axis = (ex >= ey && ex >= ez) ? 0 : (ey >= ex && ey >= ez ? 1 : 2);
        String axisName = new String[]{"x", "y", "z"}[s.axis];
        t.append("\n3) Spread of centers = max - min\n");
        t.append("x: ").append(num(c.maxX)).append(" - (").append(num(c.minX)).append(") = ").append(num(ex)).append('\n');
        t.append("y: ").append(num(c.maxY)).append(" - (").append(num(c.minY)).append(") = ").append(num(ey)).append('\n');
        t.append("z: ").append(num(c.maxZ)).append(" - (").append(num(c.minZ)).append(") = ").append(num(ez)).append('\n');
        t.append("Largest -> split axis = ").append(axisName).append('\n');

        final int axis = s.axis;
        List<AABB> sorted = new ArrayList<>(list);
        sorted.sort(Comparator.comparingDouble((AABB a) -> axisCenter(a, axis)).thenComparing(a -> a.id));
        int mid = n / 2;
        s.left = sorted.subList(0, mid);
        s.right = sorted.subList(mid, n);
        s.split = (axisCenter(sorted.get(mid - 1), axis) + axisCenter(sorted.get(mid), axis)) / 2.0;

        t.append("\n4) Sort by center.").append(axisName).append(", cut at mid = floor(").append(n).append("/2) = ").append(mid).append('\n');
        t.append("Left (").append(mid).append("):");
        for (AABB b : s.left) t.append(' ').append(b.id.replace("box_", "")).append('(').append(num(axisCenter(b, axis))).append(')');
        t.append("\nRight (").append(n - mid).append("):");
        for (AABB b : s.right) t.append(' ').append(b.id.replace("box_", "")).append('(').append(num(axisCenter(b, axis))).append(')');

        double log2 = Math.log(n) / Math.log(2);
        t.append("\n\nSort cost here: n*log2(n) = ").append(n).append(" * ").append(num(log2))
                .append(" = about ").append(num(n * log2)).append(" steps");
        s.text = t.toString();
        steps.add(s);

        explain(node.left, name + "L", depth + 1, steps);
        explain(node.right, name + "R", depth + 1, steps);
    }

    /** Phần giải thích SAH của một nút trong: các điểm cắt đã thử và điểm rẻ nhất. */
    private void explainSah(BuildStep s, StringBuilder t, AABB c, List<List<AABB>> parts,
                            StringBuilder costs, int[] chosen) {
        int axis = chosen[0];
        String axisName = "xyz".substring(axis, axis + 1);
        s.axis = axis;
        s.left = parts.get(0);
        s.right = parts.get(1);
        s.split = axisLo(c, axis) + (axisHi(c, axis) - axisLo(c, axis)) * (chosen[1] + 1) / SAH_BINS;

        t.append("\n3) Put the centers into ").append(SAH_BINS).append(" bins on each axis, try a cut between bins\n");
        t.append("cost = area(left) * nLeft + area(right) * nRight\n");
        t.append("area = 2 * (dx*dy + dy*dz + dz*dx)\n\n");
        t.append("Cuts tried (axis nLeft|nRight):\n").append(costs);
        t.append("\n4) Cheapest: axis ").append(axisName).append(" at ").append(axisName).append(" = ").append(num(s.split)).append('\n');
        double total = 0;
        String[] side = {"Left", "Right"};
        for (int i = 0; i < 2; i++) {
            List<AABB> part = parts.get(i);
            AABB b = computeBounds("part", part);
            double dx = b.maxX - b.minX, dy = b.maxY - b.minY, dz = b.maxZ - b.minZ;
            t.append(side[i]).append(" (").append(part.size()).append("):");
            for (AABB box : part) t.append(' ').append(box.id.replace("box_", ""));
            t.append("\narea = 2*(").append(num(dx)).append('*').append(num(dy)).append(" + ").append(num(dy)).append('*')
                    .append(num(dz)).append(" + ").append(num(dz)).append('*').append(num(dx)).append(") = ")
                    .append(num(b.surfaceArea())).append('\n');
            total += b.surfaceArea() * part.size();
        }
        t.append("cost = ").append(num(total));
        s.text = t.toString();
    }

    public List<String> trace(Ray ray, double tMax) {
        List<String> steps = new ArrayList<>();
        FastState s = new FastState();
        if (root != null && !Double.isNaN(test("node", "root", root.bounds, ray, tMax, s, steps))) {
            walk(root, "root", ray, tMax, s, steps);
        }
        return steps;
    }

    // Demo only: brute force tests every box in id order, recorded in the same format as trace()
    public List<String> traceBrute(Ray ray, double tMax) {
        List<AABB> sorted = new ArrayList<>(allBoxes);
        sorted.sort(Comparator.comparing((AABB a) -> a.id));
        List<String> steps = new ArrayList<>();
        FastState s = new FastState();
        for (AABB box : sorted) {
            test("box", box.id, box, ray, tMax, s, steps);
        }
        return steps;
    }

    private void walk(Node node, String name, Ray ray, double tMax, FastState s, List<String> steps) {
        if (node.isLeaf()) {
            for (AABB box : node.boxes) {
                test("box", box.id, box, ray, tMax, s, steps);
            }
            return;
        }
        double l = test("node", name + "L", node.left.bounds, ray, tMax, s, steps);
        double r = test("node", name + "R", node.right.bounds, ray, tMax, s, steps);
        boolean leftFirst = !Double.isNaN(l) && (Double.isNaN(r) || l <= r);
        Node first = leftFirst ? node.left : node.right;
        Node second = leftFirst ? node.right : node.left;
        double firstT = leftFirst ? l : r;
        double secondT = leftFirst ? r : l;
        String firstName = name + (leftFirst ? "L" : "R");
        String secondName = name + (leftFirst ? "R" : "L");
        if (!Double.isNaN(firstT)) walk(first, firstName, ray, tMax, s, steps);
        if (!Double.isNaN(secondT)) {
            if (secondT <= s.bestT + EPS) walk(second, secondName, ray, tMax, s, steps);
            else steps.add(step("prune", secondName, second.bounds, secondT, s,
                    "Prune: entry point is farther than the best box"));
        }
    }

    private double test(String kind, String id, AABB b, Ray ray, double tMax,
                        FastState s, List<String> steps) {
        double limit = Math.min(tMax, s.bestT + EPS);
        double t = intersectSlab(b, ray.ox, ray.oy, ray.oz, ray.invDx, ray.invDy, ray.invDz, limit);
        if (kind.equals("box")) {
            s.testedPrimitives++;
            if (!Double.isNaN(t)) {
                if (t < s.bestT - EPS) {
                    s.bestT = t;
                    s.bestId = id;
                } else if (Math.abs(t - s.bestT) <= EPS && s.bestId != null && id.compareTo(s.bestId) < 0) {
                    s.bestId = id;
                }
            }
        }
        String calc = axis("tx", ray.ox, ray.dx, b.minX, b.maxX) + " | "
                + axis("ty", ray.oy, ray.dy, b.minY, b.maxY) + " | "
                + axis("tz", ray.oz, ray.dz, b.minZ, b.maxZ) + " | limit="
                + (Double.isInfinite(limit) ? "inf" : String.format(java.util.Locale.US, "%.2f", limit));
        steps.add(step(kind, id, b, t, s, calc));
        return t;
    }

    private static String axis(String name, double o, double d, double min, double max) {
        if (d == 0.0) {
            return name + ": parallel, " + (o >= min && o <= max ? "inside slab" : "outside slab");
        }
        double a = (min - o) / d, b = (max - o) / d;
        return String.format(java.util.Locale.US, "%s=[%.2f, %.2f]", name, Math.min(a, b), Math.max(a, b));
    }

    private static String step(String kind, String id, AABB b, double t, FastState s, String calc) {
        return String.format(java.util.Locale.US,
                "{\"kind\":\"%s\",\"id\":\"%s\",\"min\":[%f,%f,%f],\"max\":[%f,%f,%f],"
                        + "\"t\":%s,\"best\":\"%s\",\"best_t\":%s,\"tests\":%d,\"calc\":\"%s\"}",
                kind, id, b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ,
                Double.isNaN(t) ? "null" : String.format(java.util.Locale.US, "%f", t),
                s.bestId == null ? "-" : s.bestId,
                s.bestId == null ? "null" : String.format(java.util.Locale.US, "%f", s.bestT),
                s.testedPrimitives, calc);
    }
}