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
}