/**
 * RunAllChallenges - chạy lần lượt tất cả file Challenge (lỗi rồi sửa) bằng MỘT lệnh.
 *
 * Mỗi file Challenge*_Bug / Challenge*_Fix vẫn chạy độc lập được; file này chỉ gọi main() của từng file
 * theo thứ tự để bạn xem toàn bộ kết quả liền mạch (và dán vào Section 6.2 của báo cáo).
 *
 * Cách chạy (từ thư mục java-core):
 *     javac -encoding UTF-8 -d out *.java challenges/*.java
 *     java -cp out RunAllChallenges
 */
public class RunAllChallenges {
    public static void main(String[] args) throws Exception {
        Challenge1_TieBreak_Bug.main(args);
        Challenge1_TieBreak_Fix.main(args);
        Challenge2_ParallelAxis_Bug.main(args);
        Challenge2_ParallelAxis_Fix.main(args);
        Challenge3_TreeDegradation_Bug.main(args);
        Challenge3_TreeDegradation_Fix.main(args);
        Challenge4_FairTiming_Bug.main(args);
        Challenge4_FairTiming_Fix.main(args);
    }
}
