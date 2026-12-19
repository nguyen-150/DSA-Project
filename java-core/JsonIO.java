import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

public class JsonIO {
    private static String fmt(double v) {
        return String.format(Locale.US, "%.6f", v);
    }

    private static String joinStrings(List<String> items) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append("\"").append(escape(items.get(i))).append("\"");
        }
        sb.append("]");
        return sb.toString();
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    public static void writeSceneState(Path outPath, String sceneId,
                                       List<AABB> boxes, Ray ray, double tMax) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"scene_id\": \"").append(escape(sceneId)).append("\",\n");
        sb.append("  \"boxes\": [\n");
        for (int i = 0; i < boxes.size(); i++) {
            AABB b = boxes.get(i);
            sb.append("    {\n");
            sb.append("      \"id\": \"").append(escape(b.id)).append("\",\n");
            sb.append("      \"min\": [").append(fmt(b.minX)).append(", ").append(fmt(b.minY)).append(", ").append(fmt(b.minZ)).append("],\n");
            sb.append("      \"max\": [").append(fmt(b.maxX)).append(", ").append(fmt(b.maxY)).append(", ").append(fmt(b.maxZ)).append("]\n");
            sb.append("    }").append(i < boxes.size() - 1 ? "," : "").append("\n");
        }
        sb.append("  ],\n");
        sb.append("  \"ray\": {\n");
        sb.append("    \"origin\": [").append(fmt(ray.ox)).append(", ").append(fmt(ray.oy)).append(", ").append(fmt(ray.oz)).append("],\n");
        sb.append("    \"direction\": [").append(fmt(ray.dx)).append(", ").append(fmt(ray.dy)).append(", ").append(fmt(ray.dz)).append("],\n");
        sb.append("    \"t_max\": ").append(fmt(tMax)).append("\n");
        sb.append("  }\n");
        sb.append("}\n");

        Files.createDirectories(outPath.getParent());
        Files.writeString(outPath, sb.toString(), StandardCharsets.UTF_8);
    }

    public static void writeRayResult(Path outPath, PickingResult res) throws IOException {
        boolean isMiss = (res.hitId == null);
        String tValue = isMiss ? "null" : fmt(res.t);

        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"algorithm\": \"").append(escape(res.algorithm)).append("\",\n");
        sb.append("  \"hit_id\": ").append(isMiss ? "null" : "\"" + escape(res.hitId) + "\"").append(",\n");
        sb.append("  \"t\": ").append(tValue).append(",\n");
        sb.append("  \"tested_nodes\": ").append(res.testedNodes).append(",\n");
        sb.append("  \"tested_primitives\": ").append(res.testedPrimitives).append(",\n");
        sb.append("  \"culled_boxes\": ").append(res.culledBoxes).append(",\n");
        sb.append("  \"tested_box_ids\": ").append(joinStrings(res.testedBoxIds)).append(",\n");
        sb.append("  \"skipped_box_ids\": ").append(joinStrings(res.skippedBoxIds)).append(",\n");
        sb.append("  \"query_time_ms\": ").append(fmt(res.queryTimeMs)).append(",\n");
        sb.append("  \"oracle_match\": ").append(res.oracleMatch).append("\n");
        sb.append("}\n");

        Files.createDirectories(outPath.getParent());
        Files.writeString(outPath, sb.toString(), StandardCharsets.UTF_8);
    }

    public static void writeStep(Path stepDir, String sceneId, List<AABB> boxes,
                                 Ray ray, double tMax, PickingResult res) throws IOException {
        Files.createDirectories(stepDir);
        writeSceneState(stepDir.resolve("scene_state.json"), sceneId, boxes, ray, tMax);
        writeRayResult(stepDir.resolve("ray_result.json"), res);
    }

    private static String vec3(double x, double y, double z) {
        return "[" + fmt(x) + ", " + fmt(y) + ", " + fmt(z) + "]";
    }

    /**
     * Ghi một khung hình lidar (hợp đồng M0). Không đụng tới các hàm cũ.
     * scene_state.json: boxes + ray (tia gần nhất của chùm) + robot + lidar + goal.
     * ray_result.json: các trường một-tia (của tia gần nhất, tested_box_ids là HỢP của cả chùm) + các trường chùm tia.
     */
    public static void writeLidarStep(Path stepDir, String sceneId, List<AABB> boxes, Robot robot,
                                      double[] goal, double tMax, LidarScan scan,
                                      double chosenHeadingDeg, double minFrontDistance) throws IOException {
        Files.createDirectories(stepDir);

        // ---- scene_state.json
        int n = scan.nearest;
        double rdx, rdz;
        if (n >= 0) {
            rdx = scan.dirX[n];
            rdz = scan.dirZ[n];
        } else {   // không tia nào trúng: lấy tia hướng phía trước
            rdx = scan.dirX[0];
            rdz = scan.dirZ[0];
        }
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"scene_id\": \"").append(escape(sceneId)).append("\",\n");
        sb.append("  \"boxes\": [\n");
        for (int i = 0; i < boxes.size(); i++) {
            AABB b = boxes.get(i);
            sb.append("    { \"id\": \"").append(escape(b.id)).append("\", ")
              .append("\"min\": ").append(vec3(b.minX, b.minY, b.minZ)).append(", ")
              .append("\"max\": ").append(vec3(b.maxX, b.maxY, b.maxZ)).append(" }")
              .append(i < boxes.size() - 1 ? "," : "").append("\n");
        }
        sb.append("  ],\n");
        sb.append("  \"ray\": { \"origin\": ").append(vec3(scan.originX, scan.originY, scan.originZ))
          .append(", \"direction\": ").append(vec3(rdx, 0.0, rdz))
          .append(", \"t_max\": ").append(fmt(tMax)).append(" },\n");
        sb.append("  \"robot\": { \"position\": ").append(vec3(robot.x, robot.y, robot.z))
          .append(", \"heading_deg\": ").append(fmt(robot.headingDeg))
          .append(", \"radius\": ").append(fmt(robot.radius)).append(" },\n");
        sb.append("  \"lidar\": { \"origin\": ").append(vec3(scan.originX, scan.originY, scan.originZ))
          .append(", \"t_max\": ").append(fmt(tMax)).append(" },\n");
        sb.append("  \"goal\": ").append(vec3(goal[0], goal[1], goal[2])).append("\n");
        sb.append("}\n");
        Files.writeString(stepDir.resolve("scene_state.json"), sb.toString(), StandardCharsets.UTF_8);

        // ---- ray_result.json
        boolean miss = (n < 0);
        sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"algorithm\": \"BVH_FrontToBack\",\n");
        sb.append("  \"hit_id\": ").append(miss ? "null" : "\"" + escape(scan.hitId[n]) + "\"").append(",\n");
        sb.append("  \"t\": ").append(miss ? "null" : fmt(scan.t[n])).append(",\n");
        sb.append("  \"tested_nodes\": ").append(miss ? scan.testedNodes[0] : scan.testedNodes[n]).append(",\n");
        sb.append("  \"tested_primitives\": ").append(miss ? scan.testedPrimitives[0] : scan.testedPrimitives[n]).append(",\n");
        sb.append("  \"culled_boxes\": ").append(scan.totalCulled).append(",\n");
        sb.append("  \"tested_box_ids\": ").append(joinStrings(new java.util.ArrayList<>(scan.testedBoxIds))).append(",\n");
        sb.append("  \"skipped_box_ids\": ").append(joinStrings(scan.skippedBoxIds)).append(",\n");
        sb.append("  \"query_time_ms\": ").append(fmt(scan.queryTimeMs)).append(",\n");
        sb.append("  \"oracle_match\": ").append(scan.oracleMatch).append(",\n");
        sb.append("  \"rays\": [\n");
        for (int i = 0; i < scan.rayCount; i++) {
            boolean m = (scan.hitId[i] == null);
            sb.append("    { \"dir\": ").append(vec3(scan.dirX[i], 0.0, scan.dirZ[i]))
              .append(", \"hit_id\": ").append(m ? "null" : "\"" + escape(scan.hitId[i]) + "\"")
              .append(", \"t\": ").append(m ? "null" : fmt(scan.t[i])).append(" }")
              .append(i < scan.rayCount - 1 ? "," : "").append("\n");
        }
        sb.append("  ],\n");
        sb.append("  \"total_rays\": ").append(scan.rayCount).append(",\n");
        sb.append("  \"total_tested_primitives\": ").append(scan.totalTestedPrimitives).append(",\n");
        sb.append("  \"total_culled\": ").append(scan.totalCulled).append(",\n");
        sb.append("  \"chosen_heading_deg\": ").append(fmt(Robot.normalizeDeg(chosenHeadingDeg))).append(",\n");
        sb.append("  \"min_front_distance\": ").append(fmt(minFrontDistance)).append("\n");
        sb.append("}\n");
        Files.writeString(stepDir.resolve("ray_result.json"), sb.toString(), StandardCharsets.UTF_8);
    }
}