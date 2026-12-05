import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class BVHPicker {
    private static final double EPS = 1e-9;
    private static final int LEAF_MAX_SIZE = 4;

    private static class Node {
        AABB bounds;
        Node parent;
        Node left;
        Node right;
        List<AABB> boxes;

        boolean isLeaf() {
            return left == null && right == null;
        }
    }

    private final List<AABB> allBoxes = new ArrayList<>();
    private final Map<String, Integer> indexByBoxId = new HashMap<>();
    private final Map<String, Node> leafByBoxId = new HashMap<>();
    private final int rebuildThreshold;

    private Node root;
    private int dirtyOps = 0;

    public BVHPicker(List<AABB> initialBoxes, int rebuildThreshold) {
        this.rebuildThreshold = Math.max(1, rebuildThreshold);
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

    private Node buildRecursive(List<AABB> subset, Node parent) {
        Node node = new Node();
        node.parent = parent;
        node.bounds = computeBounds("bvh_node", subset);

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
    }

    public boolean removeBox(String boxId) {
        boolean removed = removeBoxInternal(boxId, true);
        if (removed) {
            dirtyOps++;
            if (dirtyOps >= rebuildThreshold) {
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
            curr = curr.parent;
        }
    }

    public PickingResult pickFast(Ray ray, double tMax) {
        long startNs = System.nanoTime();

        FastState state = new FastState();
        if (root != null && tMax >= 0.0) {
            double invDx = 1.0 / ray.dx;
            double invDy = 1.0 / ray.dy;
            double invDz = 1.0 / ray.dz;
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

    public PickingResult pick(Ray ray, double tMax, BruteForcePicker oracle) {
        long startNs = System.nanoTime();

        TraceState state = new TraceState();
        if (root != null && tMax >= 0.0) {
            double invDx = 1.0 / ray.dx;
            double invDy = 1.0 / ray.dy;
            double invDz = 1.0 / ray.dz;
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

    private static double intersectSlab(AABB b, double ox, double oy, double oz,
                                        double invDx, double invDy, double invDz, double limit) {
        double t1 = (b.minX - ox) * invDx;
        double t2 = (b.maxX - ox) * invDx;
        double tmin = Math.min(t1, t2);
        double tmax = Math.max(t1, t2);

        double ty1 = (b.minY - oy) * invDy;
        double ty2 = (b.maxY - oy) * invDy;
        tmin = Math.max(tmin, Math.min(ty1, ty2));
        tmax = Math.min(tmax, Math.max(ty1, ty2));

        double tz1 = (b.minZ - oz) * invDz;
        double tz2 = (b.maxZ - oz) * invDz;
        tmin = Math.max(tmin, Math.min(tz1, tz2));
        tmax = Math.min(tmax, Math.max(tz1, tz2));

        if (tmax < Math.max(0.0, tmin) || tmin > limit) {
            return Double.NaN;
        }
        return Math.max(0.0, tmin);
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
}