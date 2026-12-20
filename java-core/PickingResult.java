import java.util.List;

public class PickingResult {
    public final String algorithm;//Tên thuật toán sinh ra kết quả
    public final String hitId;//Hộp trúng đầu tiên; Trượt thì hitId = null
    public final double t;// khoảng cách;Trượt thì t = -1
    public final int testedNodes;//Số nút của cây BVH đã ghé thăm
    public final int testedPrimitives;//Số hộp thật sự đã đem ra thử giao cắt
    public final int culledBoxes;//Số hộp không phải thử nhờ BVH cắt tỉa
    public final List<String> testedBoxIds;//Danh sách id để Godot tô màu
    public final List<String> skippedBoxIds;//Danh sách id để Godot tô màu
    public final double queryTimeMs;//Thời gian truy vấn
    public final boolean oracleMatch;//Có khớp với oracle không
//testedPrimitives và culledBoxes là hai con số “bằng chứng” mạnh nhất của đề tài:
//BVH chỉ cần thử vài hộp thay vì N hộp
    public PickingResult(String algorithm, String hitId, double t,
                         int testedNodes, int testedPrimitives, int culledBoxes,
                         List<String> testedBoxIds, List<String> skippedBoxIds,
                         double queryTimeMs, boolean oracleMatch) {
        this.algorithm = algorithm;
        this.hitId = hitId;
        this.t = t;
        this.testedNodes = testedNodes;
        this.testedPrimitives = testedPrimitives;
        this.culledBoxes = culledBoxes;
        this.testedBoxIds = testedBoxIds;
        this.skippedBoxIds = skippedBoxIds;
        this.queryTimeMs = queryTimeMs;
        this.oracleMatch = oracleMatch;
    }
}