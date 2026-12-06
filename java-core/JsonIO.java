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
}