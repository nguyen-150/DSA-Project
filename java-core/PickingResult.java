import java.util.List;

public class PickingResult {
    public final String algorithm;
    public final String hitId;
    public final double t;
    public final int testedNodes;
    public final int testedPrimitives;
    public final int culledBoxes;
    public final List<String> testedBoxIds;
    public final List<String> skippedBoxIds;
    public final double queryTimeMs;
    public final boolean oracleMatch;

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