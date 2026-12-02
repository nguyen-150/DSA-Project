import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
    private final Map<String, Node> leafByBoxId = new HashMap<>();
    private final int rebuildThreshold;

    private Node root;
    private int dirtyOps = 0;

    public BVHPicker(List<AABB> initialBoxes, int rebuildThreshold) {
        this.rebuildThreshold = Math.max(1, rebuildThreshold);
        if (initialBoxes != null) {
            this.allBoxes.addAll(initialBoxes);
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
        int idx = indexOfBox(boxId);
        if (idx < 0) {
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
        int idx = indexOfBox(boxId);
        if (idx < 0) {
            return false;
        }
        allBoxes.remove(idx);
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
        double leftCost = AABB.union("tmp", curr.left.bounds, box).surfaceArea();
        double rightCost = AABB.union("tmp", curr.right.bounds, box).surfaceArea();
        return (leftCost <= rightCost) ? findBestLeafForInsert(curr.left, box) : findBestLeafForInsert(curr.right, box);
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

    public PickingResult pick(Ray ray, double tMax, BruteForcePicker oracle) {
        long startNs = System.nanoTime();

        SearchState state = new SearchState();
        if (root != null && tMax >= 0.0) {
            traverse(root, ray, tMax, state);
        }

        long elapsedNs = System.nanoTime() - startNs;
        double finalT = (state.bestId == null) ? -1.0 : state.bestT;

        List<String> skippedIds = new ArrayList<>();
        for (AABB b : allBoxes) {
            if (!state.testedBoxIds.contains(b.id)) {
                skippedIds.add(b.id);
            }
        }
        int culledBoxes = Math.max(0, allBoxes.size() - state.testedBoxIds.size());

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

    private static class SearchState {
        String bestId = null;
        double bestT = Double.POSITIVE_INFINITY;
        int testedNodes = 0;
        int testedPrimitives = 0;
        List<String> testedBoxIds = new ArrayList<>();
    }

    private void traverse(Node node, Ray ray, double tMax, SearchState state) {
        state.testedNodes++;
        double limit = Math.min(tMax, state.bestT + EPS);
        Double enterT = node.bounds.intersectRay(ray, limit);
        if (enterT == null || enterT > state.bestT + EPS) {
            return;
        }

        if (node.isLeaf()) {
            for (AABB box : node.boxes) {
                state.testedPrimitives++;
                state.testedBoxIds.add(box.id);
                Double hitT = box.intersectRay(ray, Math.min(tMax, state.bestT + EPS));
                if (hitT != null) {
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

        Double leftT = (node.left != null) ? node.left.bounds.intersectRay(ray, limit) : null;
        Double rightT = (node.right != null) ? node.right.bounds.intersectRay(ray, limit) : null;

        if (leftT != null && rightT != null) {
            if (leftT <= rightT) {
                traverse(node.left, ray, tMax, state);
                if (rightT <= state.bestT + EPS) {
                    traverse(node.right, ray, tMax, state);
                }
            } else {
                traverse(node.right, ray, tMax, state);
                if (leftT <= state.bestT + EPS) {
                    traverse(node.left, ray, tMax, state);
                }
            }
        } else if (leftT != null) {
            traverse(node.left, ray, tMax, state);
        } else if (rightT != null) {
            traverse(node.right, ray, tMax, state);
        }
    }

    private int indexOfBox(String boxId) {
        for (int i = 0; i < allBoxes.size(); i++) {
            if (allBoxes.get(i).id.equals(boxId)) {
                return i;
            }
        }
        return -1;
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