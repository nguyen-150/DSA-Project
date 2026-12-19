import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Kết quả một lần quét lidar (một chùm tia). Chỉ chứa dữ liệu, không có logic. */
public class LidarScan {
    public final int rayCount;
    public final double tMax;
    public final double originX, originY, originZ;

    public final double[] dirX, dirZ;        // hướng đơn vị của từng tia (dy = 0)
    public final String[] hitId;             // null nếu tia trượt
    public final double[] t;                 // -1 nếu tia trượt
    public final double[] dist;              // t nếu trúng, tMax nếu trượt (dùng cho điều hướng)
    public final int[] testedNodes;
    public final int[] testedPrimitives;

    public int totalTestedNodes;
    public int totalTestedPrimitives;
    public int totalCulled;
    /** Hợp mọi tia, khử trùng lặp, giữ thứ tự kiểm tra. */
    public final LinkedHashSet<String> testedBoxIds = new LinkedHashSet<>();
    public List<String> skippedBoxIds = new ArrayList<>();
    public double queryTimeMs;

    /** true nếu mọi tia khớp oracle (hoặc không kiểm chứng). */
    public boolean oracleMatch = true;
    public int mismatchCount = 0;
    public String firstMismatch = null;

    /** Chỉ số tia gần nhất trong số các tia trúng, -1 nếu không tia nào trúng. */
    public int nearest = -1;

    public LidarScan(int rayCount, double tMax, double ox, double oy, double oz) {
        this.rayCount = rayCount;
        this.tMax = tMax;
        this.originX = ox;
        this.originY = oy;
        this.originZ = oz;
        this.dirX = new double[rayCount];
        this.dirZ = new double[rayCount];
        this.hitId = new String[rayCount];
        this.t = new double[rayCount];
        this.dist = new double[rayCount];
        this.testedNodes = new int[rayCount];
        this.testedPrimitives = new int[rayCount];
    }
}
