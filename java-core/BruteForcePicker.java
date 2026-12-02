import java.util.ArrayList;
import java.util.List;

public class BruteForcePicker {
    private static final double EPS = 1e-9;

    public PickingResult pick(List<AABB> boxes, Ray ray, double tMax) {
        long startNs = System.nanoTime();

        String bestId = null;
        double bestT = Double.POSITIVE_INFINITY;
        int testedPrimitives = 0;
        List<String> testedIds = new ArrayList<>();

        for (AABB box : boxes) {
            testedPrimitives++;
            testedIds.add(box.id);
            Double hitT = box.intersectRay(ray, Math.min(tMax, bestT + EPS));
            if (hitT != null) {
                if (hitT < bestT - EPS) {
                    bestT = hitT;
                    bestId = box.id;
                } else if (Math.abs(hitT - bestT) <= EPS && bestId != null && box.id.compareTo(bestId) < 0) {
                    bestId = box.id;
                }
            }
        }

        long elapsedNs = System.nanoTime() - startNs;
        double finalT = (bestId == null) ? -1.0 : bestT;

        return new PickingResult(
                "BruteForceOracle",
                bestId,
                finalT,
                0,
                testedPrimitives,
                0,
                testedIds,
                new ArrayList<>(),
                elapsedNs / 1_000_000.0,
                true
        );
    }
}