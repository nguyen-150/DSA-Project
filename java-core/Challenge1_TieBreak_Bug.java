import java.util.List;

/**
 * =====================================================================================
 *  CHALLENGE 1 (BẢN LỖI): Hai hộp cùng khoảng cách - "hòa" - thì chọn hộp nào?
 * =====================================================================================
 *
 *  BỐI CẢNH CHO NGƯỜI NGOÀI NGÀNH
 *  ------------------------------
 *  Bài toán: bắn một "tia" vào cảnh 3D và hỏi "tia chạm vật nào ĐẦU TIÊN?".
 *  Nhưng nếu hai vật cùng bị chạm ở CÙNG một khoảng cách (ví dụ hai chiếc hộp có mặt trước
 *  nằm trên cùng một mặt phẳng) thì "đầu tiên" không còn duy nhất. Chọn cái nào cũng đúng
 *  về hình học, nhưng máy tính cần MỘT câu trả lời cố định.
 *
 *  Quy ước của nhóm: nếu hòa, chọn hộp có id NHỎ HƠN theo thứ tự chữ cái (box_A thắng box_B).
 *
 *  LỖI XẢY RA THẾ NÀO KHI THIẾU QUY ƯỚC NÀY?
 *  -----------------------------------------
 *  Thuật toán BVH duyệt các hộp theo một thứ tự nào đó (phụ thuộc cách cây được dựng).
 *  Nếu không có luật "id nhỏ hơn thắng", hộp được duyệt TRƯỚC sẽ thắng.
 *  Hậu quả: kết quả thay đổi khi ta đổi thứ tự thêm hộp vào cảnh, trong khi cảnh về mặt hình học
 *  vẫn y hệt. Và BVH sẽ trả lời KHÁC với thuật toán vét cạn (oracle), nên phép kiểm tra
 *  "oracle_match" bị báo sai dù cả hai đáp án đều hợp lý.
 *
 *  FILE NÀY LÀM GÌ?
 *  ----------------
 *  Dùng BVHPicker_Bug1 (bản sao của BVHPicker, đã XÓA nhánh tie-break) trên cùng một cảnh
 *  hai hộp, thử HAI thứ tự thêm hộp, rồi so với oracle. Xem bản sửa ở Challenge1_TieBreak_Fix.java.
 *
 *  Cách chạy (từ thư mục java-core):
 *      javac -encoding UTF-8 -d out *.java challenges/*.java
 *      java -cp out Challenge1_TieBreak_Bug
 */
public class Challenge1_TieBreak_Bug {

    public static void main(String[] args) {
        ChallengeUtil.banner("CHALLENGE 1 (BUG): tie-break removed from the BVH");

        // ---------------------------------------------------------------------------------
        // Bước 1: dựng cảnh. Hai hộp có MẶT TRƯỚC cùng nằm trên mặt phẳng x = 2.
        //   box_A: chiếu rộng từ x=2 đến x=3 (to hơn, y và z từ -1 đến 1)
        //   box_B: chiếu rộng từ x=2 đến x=4 (nhỏ hơn, y và z từ -0.5 đến 0.5)
        // Tia bắn từ gốc (0,0,0) theo hướng +X sẽ chạm cả hai hộp ở khoảng cách t = 2.
        // => HÒA. Theo quy ước, box_A (id nhỏ hơn) phải thắng.
        // ---------------------------------------------------------------------------------
        AABB boxA = new AABB("box_A", 2, -1, -1, 3, 1, 1);
        AABB boxB = new AABB("box_B", 2, -0.5, -0.5, 4, 0.5, 0.5);
        Ray ray = new Ray(0, 0, 0, 1, 0, 0);   // gốc (0,0,0), hướng +X
        double tMax = 50.0;                      // chỉ quan tâm vật trong vòng 50 đơn vị

        // Bước 2: chuẩn bị HAI thứ tự thêm hộp vào cảnh: (B rồi A) và (A rồi B).
        List<AABB> orderBA = List.of(boxB, boxA);
        List<AABB> orderAB = List.of(boxA, boxB);

        // Bước 3: "oracle" = thuật toán vét cạn, luôn đúng. Ta dùng nó làm đáp án chuẩn.
        BruteForcePicker oracle = new BruteForcePicker();

        int mismatches = 0;
        mismatches += runOne("order B,A", orderBA, ray, tMax, oracle);
        mismatches += runOne("order A,B", orderAB, ray, tMax, oracle);

        // Bước 4: kết luận (tự tính, không viết cứng).
        System.out.println();
        if (mismatches > 0) {
            System.out.println("BUG REPRODUCED: the BVH without tie-break disagrees with the oracle in "
                    + mismatches + " of 2 orderings.");
            System.out.println("The answer depends on insertion order, although the geometry is identical.");
        } else {
            System.out.println("Bug NOT reproduced on this scene (unexpected).");
        }
    }

    /** Chạy một thứ tự thêm hộp, in kết quả của oracle và của BVH lỗi. Trả về 1 nếu hai bên khác nhau, 0 nếu giống. */
    private static int runOne(String label, List<AABB> boxes, Ray ray, double tMax, BruteForcePicker oracle) {
        // Đáp án chuẩn từ oracle (có luật tie-break nên luôn là box_A).
        PickingResult expected = oracle.pick(boxes, ray, tMax);

        // Đáp án của BVH LỖI. Tham số 10 là "ngưỡng dựng lại cây", không quan trọng ở đây.
        BVHPicker_Bug1 bvh = new BVHPicker_Bug1(boxes, 10);
        PickingResult actual = bvh.pick(ray, tMax, oracle);

        System.out.println(label + ":");
        System.out.println("   oracle      -> " + ChallengeUtil.describe(expected));
        System.out.println("   buggy BVH   -> " + ChallengeUtil.describe(actual)
                + "   oracle_match=" + actual.oracleMatch);
        return actual.oracleMatch ? 0 : 1;
    }
}
