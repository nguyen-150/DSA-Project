
/**vét cạn, đóng vai oracle
Thuật toán: duyệt mọi hộp, gọi intersectRay, giữ hộp có t nhỏ nhất.
Hai chi tiết đáng nói:
1. Cắt sớm: truyền Math.min(tMax, bestT + EPS) vào intersectRay. Hộp nào chắc
chắn xa hơn hộp tốt nhất hiện tại thì bị loại ngay trong phép giao.
2. Luật hòa (tie-break): nếu hai hộp có |t1 - t2| <= TIE_EPS (1e-6) thì chọn hộp có id
nhỏ hơn theo thứ tự từ điển. Lý do: nếu hai hộp có mặt trước trùng nhau thì cả hai
đều “đúng”, nhưng máy cần một đáp án cố định, không phụ thuộc thứ tự thêm hộp.
nếu hitT < bestT - EPS -> hộp mới rõ ràng gần hơn: thay cả id lẫn t
nếu |hitT - bestT| <= EPS và id nhỏ hơn -> hòa: chỉ đổi id
Dùng dung sai thay vì == vì số thực có sai số làm tròn.
Hai phiên bản:
• pick(...): có ghi danh sách testedIds. Dùng làm oracle và để xuất JSON.
• pickFast(...): cùng kết quả (hitId, t) nhưng không ghi sổ. Dùng làm đường cơ sở
công bằng khi đo thời gian.
Độ phức tạp: thời gian O(N), bộ nhớ phụ O(1) (bản pick là O(N) vì ghi danh sách id).

chọn nó làm oracle: quá đơn giản đẻ sai (nếu BVH khác với nó thì gần như lỗi nằm ở BVH  )
*/
import java.util.ArrayList;
import java.util.List;

public class BruteForcePicker {
    /** Dung sai hòa (tie-break) dùng chung cho oracle và BVH: |t1 - t2| <= TIE_EPS -> chọn id nhỏ hơn. */
    public static final double TIE_EPS = 1e-6; //hai ngưỡng dung sai xét hai t là hoà,tránh lỗi làn tròn số thực khi so sánh ==
    private static final double EPS = TIE_EPS;
// bản ghi vết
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
// bản đo hiệu năng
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
// lý do tồn tại hai cách tính
// - pick(): vừa tìm vật trúng vừa ghi lại danh sách vật đã thử (để xuất file/vẽ hình), nên tốn thêm thời gian ghi sổ.
// - pickFast(): chỉ tìm vật trúng mà không ghi sổ (để bấm giờ đo tốc độ cho công bằng).