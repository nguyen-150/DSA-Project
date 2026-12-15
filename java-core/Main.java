import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class Main {
    public static void main(String[] args) throws Exception {
        List<AABB> boxes = new ArrayList<>();
        boxes.add(new AABB("box_A", 2.0, -1.0, -1.0, 3.0, 1.0, 1.0));
        boxes.add(new AABB("box_B", 5.0, -1.0, -1.0, 6.0, 1.0, 1.0));
        boxes.add(new AABB("box_C", -2.0, 2.0, -1.0, -1.0, 3.0, 1.0));

        BruteForcePicker oracle = new BruteForcePicker();
        BVHPicker bvh = new BVHPicker(boxes, 20);

        Ray ray = new Ray(0.0, 0.0, 0.0, 1.0, 0.0, 0.0);
        double tMax = 50.0;

        PickingResult res = bvh.pick(ray, tMax, oracle);
        System.out.println("Hit: " + res.hitId + " at t=" + res.t + " | match=" + res.oracleMatch
                + " | testedPrims=" + res.testedPrimitives + " | culled=" + res.culledBoxes);

        // Fuzz check 500 tia ngẫu nhiên (kèm tia song song trục & gốc trong hộp)
        runFuzzCheck(bvh, oracle, 500);

        // Tia song song trục nằm đúng trên mặt/cạnh hộp (ca từng làm BVH báo trượt) + cây SAH
        runFaceGrazingFuzz(oracle, 2000);
        runAcceptanceDynamicCheck(oracle, 500, 200);

        // Ví dụ cập nhật động: xóa box_A thì box_B tại t=5 sẽ thành vật thể trúng gần nhất
        bvh.removeBox("box_A");
        PickingResult afterRemove = bvh.pick(ray, tMax, oracle);
        System.out.println("After removing box_A -> Hit: " + afterRemove.hitId + " at t=" + afterRemove.t);

        Path sharedDir = Path.of("../shared-data");
        JsonIO.writeSceneState(sharedDir.resolve("scene_state.json"), "demo_ab_t2_t5", bvh.getBoxes(), ray, tMax);
        JsonIO.writeRayResult(sharedDir.resolve("ray_result.json"), afterRemove);
    }

    private static void runFuzzCheck(BVHPicker bvh, BruteForcePicker oracle, int trials) {
        Random rng = new Random(42);
        List<AABB> current = bvh.getBoxes();
        for (int i = 0; i < trials; i++) {
            double ox = (rng.nextDouble() - 0.5) * 12.0;
            double oy = (rng.nextDouble() - 0.5) * 12.0;
            double oz = (rng.nextDouble() - 0.5) * 12.0;

            double dx, dy, dz;
            switch (i % 4) {
                case 0 -> {
                    dx = 1.0; dy = 0.0; dz = 0.0;
                }
                case 1 -> {
                    dx = 0.0; dy = -1.0; dz = 0.0;
                }
                case 2 -> {
                    dx = 0.0; dy = 0.0; dz = 1.0;
                }
                default -> {
                    dx = rng.nextDouble() - 0.5;
                    dy = rng.nextDouble() - 0.5;
                    dz = rng.nextDouble() - 0.5;
                }
            }

            Ray r = new Ray(ox, oy, oz, dx, dy, dz);
            double tMax = 5.0 + rng.nextDouble() * 45.0;

            PickingResult bvhRes = bvh.pick(r, tMax, null);
            PickingResult refRes = oracle.pick(current, r, tMax);

            boolean sameId = (bvhRes.hitId == null && refRes.hitId == null)
                    || (bvhRes.hitId != null && bvhRes.hitId.equals(refRes.hitId));
            boolean sameT = (bvhRes.hitId == null && refRes.hitId == null)
                    || (Math.abs(bvhRes.t - refRes.t) <= 1e-5);

            if (!sameId || !sameT) {
                throw new AssertionError("Mismatch at trial " + i
                        + ": BVH=(" + bvhRes.hitId + ", " + bvhRes.t + ") vs Oracle=(" + refRes.hitId + ", " + refRes.t + ")");
            }
        }
        System.out.println("Fuzz check passed: " + trials + "/" + trials + " rays matched oracle.");
    }

    private static List<AABB> randomBoxes(int count, Random rng, double spread) {
        List<AABB> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double cx = (rng.nextDouble() - 0.5) * spread;
            double cy = (rng.nextDouble() - 0.5) * spread;
            double cz = (rng.nextDouble() - 0.5) * spread;
            // tọa độ làm tròn 0.5 để nhiều mặt hộp trùng nhau -> nhiều ca biên/hòa
            cx = Math.round(cx * 2) / 2.0;
            cy = Math.round(cy * 2) / 2.0;
            cz = Math.round(cz * 2) / 2.0;
            double sx = 0.5 + Math.floor(rng.nextDouble() * 3) * 0.5;
            double sy = 0.5 + Math.floor(rng.nextDouble() * 3) * 0.5;
            double sz = 0.5 + Math.floor(rng.nextDouble() * 3) * 0.5;
            list.add(new AABB(String.format("b%04d", i), cx, cy, cz, cx + sx, cy + sy, cz + sz));
        }
        return list;
    }

    /** Tia có gốc nằm đúng trên mặt/cạnh của một hộp thật và hướng song song một trục. */
    private static void runFaceGrazingFuzz(BruteForcePicker oracle, int trials) {
        Random rng = new Random(77);
        List<AABB> boxes = randomBoxes(300, rng, 20.0);
        for (BVHPicker.Strategy strategy : BVHPicker.Strategy.values()) {
            BVHPicker bvh = new BVHPicker(boxes, 1000, strategy);
            int hits = 0;
            for (int i = 0; i < trials; i++) {
                AABB b = boxes.get(rng.nextInt(boxes.size()));
                double ox = rng.nextBoolean() ? b.minX : b.maxX;
                double oy = rng.nextBoolean() ? b.minY : b.maxY;
                double oz = rng.nextBoolean() ? b.minZ : b.maxZ;
                double sign = rng.nextBoolean() ? 1.0 : -1.0;
                Ray r;
                switch (i % 3) {
                    case 0 -> r = new Ray(ox - sign * 8.0, oy, oz, sign, 0.0, 0.0);
                    case 1 -> r = new Ray(ox, oy - sign * 8.0, oz, 0.0, sign, 0.0);
                    default -> r = new Ray(ox, oy, oz - sign * 8.0, 0.0, 0.0, sign);
                }
                double tMax = 40.0;
                assertSame("face-grazing " + strategy + " #" + i, bvh.pick(r, tMax, null), oracle.pick(boxes, r, tMax));
                assertSame("face-grazing fast " + strategy + " #" + i, bvh.pickFast(r, tMax), oracle.pick(boxes, r, tMax));
                if (oracle.pick(boxes, r, tMax).hitId != null) hits++;
            }
            System.out.println("Face-grazing fuzz passed (" + strategy + "): " + trials + "/" + trials
                    + " rays (" + hits + " hits).");
        }
    }

    /**
     * Thẻ nghiệm thu GĐ2: 500 hộp, 200 thao tác add/move/remove, refit + rebuild khi hộp cha phình (x2.0).
     * Sau MỖI thao tác kiểm 20 tia so với oracle.
     */
    private static void runAcceptanceDynamicCheck(BruteForcePicker oracle, int boxCount, int ops) {
        for (BVHPicker.Strategy strategy : BVHPicker.Strategy.values()) {
            Random rng = new Random(2026);
            List<AABB> initial = randomBoxes(boxCount, rng, 40.0);
            BVHPicker bvh = new BVHPicker(initial, Integer.MAX_VALUE, strategy, 2.0);
            int nextId = boxCount;
            for (int op = 0; op < ops; op++) {
                List<AABB> cur = bvh.getBoxes();
                switch (op % 3) {
                    case 0 -> {
                        double cx = (rng.nextDouble() - 0.5) * 40.0;
                        double cy = (rng.nextDouble() - 0.5) * 40.0;
                        double cz = (rng.nextDouble() - 0.5) * 40.0;
                        bvh.addBox(new AABB(String.format("b%04d", nextId++), cx, cy, cz, cx + 1, cy + 1, cz + 1));
                    }
                    case 1 -> {
                        AABB t = cur.get(rng.nextInt(cur.size()));
                        // dịch xa để ép hộp cha phình
                        double dx = (rng.nextDouble() - 0.5) * 30.0;
                        double dy = (rng.nextDouble() - 0.5) * 30.0;
                        double dz = (rng.nextDouble() - 0.5) * 30.0;
                        bvh.moveBox(t.id, t.minX + dx, t.minY + dy, t.minZ + dz, t.maxX + dx, t.maxY + dy, t.maxZ + dz);
                    }
                    default -> bvh.removeBox(cur.get(rng.nextInt(cur.size())).id);
                }
                List<AABB> now = bvh.getBoxes();
                for (int k = 0; k < 20; k++) {
                    Ray r = new Ray((rng.nextDouble() - 0.5) * 50, (rng.nextDouble() - 0.5) * 50, (rng.nextDouble() - 0.5) * 50,
                            rng.nextDouble() - 0.5, rng.nextDouble() - 0.5, rng.nextDouble() - 0.5);
                    assertSame("dynamic " + strategy + " op " + op, bvh.pickFast(r, 100.0), oracle.pick(now, r, 100.0));
                }
            }
            System.out.println("Acceptance dynamic check passed (" + strategy + "): " + boxCount + " boxes, " + ops
                    + " ops, rebuilds=" + (bvh.getRebuildCount() - 1) + ", treeCost=" + String.format("%.2f", bvh.treeCost()));
        }
    }

    private static void assertSame(String label, PickingResult a, PickingResult b) {
        boolean sameId = (a.hitId == null && b.hitId == null) || (a.hitId != null && a.hitId.equals(b.hitId));
        boolean sameT = (a.hitId == null && b.hitId == null) || Math.abs(a.t - b.t) <= 1e-5;
        if (!sameId || !sameT) {
            throw new AssertionError(label + ": got (" + a.hitId + ", " + a.t + ") vs oracle (" + b.hitId + ", " + b.t + ")");
        }
    }
}
