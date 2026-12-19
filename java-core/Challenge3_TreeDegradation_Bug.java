/**
 * =====================================================================================
 *  CHALLENGE 3 (BẢN LỖI): cây bị "xuống cấp" sau nhiều lần di chuyển vật thể
 * =====================================================================================
 *
 *  BỐI CẢNH CHO NGƯỜI NGOÀI NGÀNH
 *  ------------------------------
 *  BVH (Bounding Volume Hierarchy = "cây các hộp bao") giống như một hệ thống tủ đựng đồ:
 *    - Lá của cây là những ngăn tủ nhỏ, mỗi ngăn chứa vài vật thể ở GẦN NHAU.
 *    - Mỗi nút trên cây có một "hộp bao" vừa khít mọi thứ bên dưới nó.
 *  Khi bắn tia, nếu tia không chạm hộp bao của một nút thì ta bỏ qua CẢ NHÁNH, rất nhanh.
 *
 *  Vấn đề: khi một vật thể BỊ DI CHUYỂN, ta có hai cách cập nhật cây:
 *    1) REFIT (nhẹ): chỉ tính lại các hộp bao trên đường từ ngăn tủ đó lên gốc. Rất rẻ.
 *       NHƯNG vật vẫn ở NGĂN TỦ CŨ, dù giờ nó đã ở xa những vật cùng ngăn.
 *       Hộp bao của ngăn đó (và của tổ tiên) buộc phải GIÃN RA để chứa vật bay xa,
 *       làm các hộp chồng lấn lên nhau, mất khả năng loại bỏ cả nhánh.
 *    2) REBUILD (nặng): dựng lại cả cây từ đầu. Cây tốt trở lại nhưng tốn công.
 *
 *  Nếu chỉ REFIT mãi: kết quả VẪN ĐÚNG nhưng truy vấn CHẬM dần (tiến về việc kiểm tra mọi vật).
 *
 *  Cơ chế bảo vệ trong code thật (BVHPicker): tham số inflationLimit. Mỗi nút nhớ diện tích hộp bao
 *  lúc mới dựng (builtArea). Nếu sau refit, một hộp bao to hơn inflationLimit lần (ví dụ 2.0) so với
 *  lúc dựng, cây tự dựng lại.
 *
 *  FILE NÀY LÀM GÌ?
 *  ----------------
 *  TẮT cơ chế bảo vệ (inflationLimit = vô cực, rebuildThreshold = vô hạn, tức chỉ refit),
 *  di chuyển 2000 hộp đi xa rồi đo. Không cần bản sao code vì lỗi ở đây nằm ở CÁCH CẤU HÌNH,
 *  không nằm trong thuật toán. Xem bản đã sửa ở Challenge3_TreeDegradation_Fix.java.
 *
 *  Các con số đo:
 *    - "tree cost": chi phí SAH kỳ vọng của cây, càng NHỎ càng tốt.
 *    - "avg boxes tested per ray": trung bình số hộp phải kiểm tra cho mỗi tia, càng ít càng tốt.
 *
 *  Cách chạy (từ thư mục java-core):
 *      javac -encoding UTF-8 -d out *.java challenges/*.java
 *      java -cp out Challenge3_TreeDegradation_Bug
 */
public class Challenge3_TreeDegradation_Bug {

    public static void main(String[] args) {
        ChallengeUtil.banner("CHALLENGE 3 (BUG): refit only, no protection against tree degradation");

        // Double.POSITIVE_INFINITY = "ngưỡng phình là vô cực" = không bao giờ dựng lại vì hộp phình.
        // Thí nghiệm 1: di chuyển RẤT XA (tối đa 15 đơn vị mỗi trục) - trường hợp xấu nhất.
        ChallengeUtil.runDegradationExperiment("[REFIT ONLY, large moves: inflationLimit = infinity]",
                Double.POSITIVE_INFINITY, 15.0);
        System.out.println();
        // Thí nghiệm 2: di chuyển NHẸ (tối đa 0.75 đơn vị mỗi trục) - giống benchmark động của dự án.
        ChallengeUtil.runDegradationExperiment("[REFIT ONLY, small moves: inflationLimit = infinity]",
                Double.POSITIVE_INFINITY, 0.75);

        System.out.println();
        System.out.println("Read the numbers: answers stay correct, but compare 'after' with 'fresh rebuild'.");
        System.out.println("A big gap means the tree degraded and every query now tests more boxes than necessary.");
    }
}
