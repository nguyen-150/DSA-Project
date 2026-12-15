# B13: Fast Object Picking in 3D Scenes

Ray picking over many 3D objects (approximated by axis-aligned bounding boxes, AABB).
A ray is shot into the scene and the first box it hits is returned. Two methods are
compared: a brute-force scan (the oracle, O(N)) and a BVH (bounding volume hierarchy)
with front-to-back traversal and dynamic updates (add / move / remove, refit / rebuild).

The project is split into two programs that talk only through JSON files:

- **Java Core** computes the picking results and writes JSON.
- **Godot 4 client** reads the JSON and renders the scene, the ray and the statistics.
  It never computes picking itself, which is what lets us check the Java results visually.

## Repository layout

| Folder | Content |
|---|---|
| `java-core/` | Java sources: oracle (`BruteForcePicker`), `BVHPicker`, JSON export, scenario and benchmark runners |
| `godot-client/` | Godot 4 project (open `project.godot`) |
| `shared-data/` | JSON written by Java and read by Godot (`scenarios/<name>/step_N/`) |
| `benchmark-results/` | CSV benchmark results (1k to 100k boxes) and charts |
| `report/` | Report drafts and screenshots |

## Requirements

- **Godot 4.6.3 stable** (the project was created with the .NET edition; no C# code is used).
- **JDK 17 or newer** (the code uses language features from Java 14+).

## Run the Godot viewer

1. Open `godot-client/project.godot` with Godot.
2. Press **F5**.

Controls:

| Input | Action |
|---|---|
| Left mouse drag | Orbit the camera |
| Mouse wheel | Zoom |
| `T` | Top-down 2D view |
| `Esc` | Back to the 3D view |
| Scenario dropdown | Choose a scenario |
| Back / Next step / Reset | Move through the steps of a scenario |

Colors: green = hit box, orange = tested but missed, gray = culled by the BVH.
The yellow line is the ray, the white dot is its origin, the red dot is the hit point.

The viewer reads `shared-data/scenarios/<name>/step_N/`. To show a new scenario,
add its folder name to `SCENARIOS` in `godot-client/scripts/DemoController.gd`.

## Run the Java core

From the `java-core/` folder:

```bash
javac *.java
java ScenarioRunner    # checks against the oracle, exports shared-data/scenarios
java BenchmarkRunner   # writes CSV files into benchmark-results/
```

Run these commands from inside `java-core/` because output paths are relative (`../shared-data`).

## JSON format

Each step folder contains two files.

`scene_state.json`: `scene_id`, `boxes` (`id`, `min [x,y,z]`, `max [x,y,z]`),
`ray` (`origin`, `direction` (unit vector), `t_max`).

`ray_result.json`: `algorithm`, `hit_id` and `t` (both `null` on a miss), `tested_nodes`,
`tested_primitives`, `culled_boxes`, `tested_box_ids`, `skipped_box_ids`, `query_time_ms`, `oracle_match`.

Coordinates are Y-up and right-handed (same as Godot). Numbers use a dot as decimal separator.

## Scenarios

| Scenario | What it shows |
|---|---|
| `ab_t2_t5` | Three boxes; the ray hits box A at t = 2 |
| `dynamic_move_box_a` | Step 1: hit A at t = 2. Step 2: A is moved away, the ray hits B at t = 5 |
| `occluded_cluster_50` | 50 boxes; a front box hides the rest, 47 boxes are culled by the BVH |

## Known limitations

- The viewer is tested in the Godot editor on Windows. Mac and exported builds are not tested yet.
- The viewer replays results computed in advance by Java; it does not run Java.
