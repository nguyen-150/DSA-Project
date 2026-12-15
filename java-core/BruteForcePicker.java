import java.util.ArrayList;
import java.util.List;

public class BruteForcePicker {
    /** Dung sai hòa (tie-break) dùng chung cho oracle và BVH: |t1 - t2| <= TIE_EPS -> chọn id nhỏ hơn. */
    public static final double TIE_EPS = 1e-6;
    private static final double EPS = TIE_EPS;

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

    /**
     * Bản brute-force "sạch" để đo hiệu năng công bằng: không tạo danh sách id, không object phụ,
     * chỉ một vòng lặp O(N) và cùng luật tie-break với {@link #pick}. Kết quả (hitId, t) giống hệt pick().
     */
    public PickingResult pickFast(List<AABB> boxes, Ray ray, double tMax) {
        long startNs = System.nanoTime();

        String bestId = null;
        double bestT = Double.POSITIVE_INFINITY;
        for (int i = 0, n = boxes.size(); i < n; i++) {
            AABB box = boxes.get(i);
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
        return new PickingResult(
                "BruteForce_Fast",
                bestId,
                (bestId == null) ? -1.0 : bestT,
                0,
                boxes.size(),
                0,
                List.of(),
                List.of(),
                elapsedNs / 1_000_000.0,
                true
        );
    }
}
