# B13: Fast Object Picking in 3D Scenes
 
Ray picking over many 3D objects (approximated by axis-aligned bounding boxes, AABB).
A ray is shot into the scene and the first box it hits is returned. Two methods are
compared: a brute-force scan (the oracle, O(N)) and a BVH (bounding volume hierarchy)
with front-to-back traversal and dynamic updates (add / move / remove, refit / rebuild).
The BVH can be built with a median split or with SAH (surface area heuristic).
 
The project is split into two programs that talk only through JSON files:
 
- **Java Core** computes the picking results and writes JSON.
- **Godot 4 client** reads the JSON and renders the scene, the ray and the statistics.
  It never computes picking itself, which is what lets us check the Java results visually.
 
## Repository layout
 
| Folder | Content |
|---|---|
| `java-core/` | Java sources: oracle (`BruteForcePicker`), `BVHPicker`, JSON export, scenario / edge-case / LiDAR / benchmark runners, challenge (bug and fix) files, `plot_benchmarks.py` |
| `godot-client/` | Godot 4 project (open `project.godot`) |
| `shared-data/` | JSON written by Java and read by Godot (`scenarios/<name>/step_N/`) |
| `benchmark-results/` | CSV benchmark results (1k to 100k boxes) and generated charts (`charts/`) |
| `report/` | Report images (copied from the charts by `plot_benchmarks.py`) |
 
## Requirements
 
- **Godot 4.6.3 stable** (the project was created with the .NET edition; no C# code is used).
- **JDK 17 or newer** (the code uses language features from Java 14+).
- **Python 3 with `pandas`, `numpy`, `matplotlib`** (only to regenerate the benchmark charts).
 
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
| Play + speed slider | Replay the steps automatically (1 to 20 steps per second) |
 
Colors: green = hit box, orange = tested but missed, gray = culled by the BVH, blue = untouched box.
The yellow line is the ray, the white dot is its origin, the red dot is the hit point.
In LiDAR scenarios the cyan sphere is the robot (with its heading arrow and trail), the magenta marker
is the goal, and boxes whose id starts with `obstacle` are drawn in bright orange.
 
The viewer reads `shared-data/scenarios/<name>/step_N/`. To show a new scenario,
add its folder name to `SCENARIOS` in `godot-client/scripts/DemoController.gd`.
 
## Run the Java core
 
From the `java-core/` folder:
 
```bash
javac -encoding UTF-8 -d out *.java
java -cp out ScenarioRunner      # fuzz / lifecycle checks against the oracle, then exports every scenario
java -cp out BenchmarkRunner     # writes CSV files into ../benchmark-results/
```
 
Run these commands from inside `java-core/` because output paths are relative (`../shared-data`).
Every runner stops with an error if the BVH ever disagrees with the oracle.
 
All entry points:
 
| Class | Purpose |
|---|---|
| `Main` | Small demo plus fuzz checks (random rays, face-grazing rays, dynamic updates) |
| `ScenarioRunner` | Runs the checks and exports `ab_t2_t5`, `occluded_cluster_50`, `dynamic_move_box_a`, `maze_sweep`, and calls `EdgeCaseRunner` and `LidarRunner` |
| `EdgeCaseRunner` | Exports `edge_miss`, `edge_tie_break`, `edge_axis_parallel`, `edge_origin_inside` |
| `EdgeCaseTests` | Unit tests for the edge cases (expected values are hard-coded, so the oracle is checked too) |
| `LidarRunner` | Simulates a robot with a 72-ray LiDAR in a maze and exports `lidar_robot` (called by `ScenarioRunner`) |
| `BenchmarkRunner` | All benchmarks below. `java -cp out BenchmarkRunner lidar` runs only the LiDAR benchmark |
| `ChallengeScenarioRunner` | Exports `challenge1_tie_break` and `challenge2_parallel_axis` (step 1 = buggy version, step 2 = fixed version) |
| `RunAllChallenges` | Runs all `Challenge*_Bug` / `Challenge*_Fix` files in order |
 
## Benchmarks and charts
 
`BenchmarkRunner` writes these files into `benchmark-results/`:
 
| CSV | What it measures |
|---|---|
| `bvh_vs_oracle.csv` | Static query time (avg and p95) and tested primitives, brute force vs BVH, 1k to 100k boxes |
| `dynamic_refit_vs_rebuild.csv` | Cost of updates and later queries: refit only vs full rebuild |
| `memory_usage.csv` | Build time, memory, node count, depth and tree cost for MEDIAN vs SAH |
| `distributions_worst_case.csv` | Different box distributions, including worst cases |
| `lidar_throughput.csv` | Rays per second for the LiDAR workload (static and with moving obstacles) |
 
To regenerate the charts (written to `benchmark-results/charts/` and copied to `report/images/`):
 
```bash
python java-core/plot_benchmarks.py
```
 
Timings depend on the machine and the JVM, so rerunning gives similar but not identical numbers.
 
## Challenges (bug and fix)
 
Four known problems are kept as a pair of files each, `Challenge<N>_*_Bug.java` and `Challenge<N>_*_Fix.java`:
 
| Challenge | Problem |
|---|---|
| 1. Tie-break | Two boxes at the same distance: the buggy version returns `box_B`, the fixed one `box_A` |
| 2. Parallel axis | A ray lying exactly on a box face was reported as a miss |
| 3. Tree degradation | Refit-only updates keep results correct but queries slow down as boxes move far away; the fix uses `inflationLimit` to trigger a rebuild |
| 4. Fair timing | Timing `pick()` (which also records tested / skipped ids in O(N)) makes the BVH look slow; the fix times `pickFast()` against `BruteForce_Fast` |
 
`BVHPicker_Bug1.java` and `BVHPicker_Bug2.java` are the buggy BVH versions used by challenges 1 and 2.
Run `java -cp out RunAllChallenges` for the console output, or `java -cp out ChallengeScenarioRunner`
to export the before / after scenarios for Godot (add the two names to `SCENARIOS` to show them).
 
## JSON format
 
Each step folder contains two files.
 
`scene_state.json`: `scene_id`, `boxes` (`id`, `min [x,y,z]`, `max [x,y,z]`),
`ray` (`origin`, `direction` (unit vector), `t_max`).
LiDAR scenarios add `robot` (`position`, `heading_deg`, `radius`), `lidar` (`origin`, `t_max`) and `goal`.
 
`ray_result.json`: `algorithm`, `hit_id` and `t` (both `null` on a miss), `tested_nodes`,
`tested_primitives`, `culled_boxes`, `tested_box_ids`, `skipped_box_ids`, `query_time_ms`, `oracle_match`.
LiDAR scenarios add per-frame totals: `rays`, `total_rays`, `total_tested_primitives`, `total_culled`,
`chosen_heading_deg`, `min_front_distance`.
 
Coordinates are Y-up and right-handed (same as Godot). Numbers use a dot as decimal separator.
 
## Scenarios
 
Shown in the viewer (listed in `SCENARIOS`):
 
| Scenario | Steps | What it shows |
|---|---|---|
| `ab_t2_t5` | 1 | Three boxes; the ray hits box A at t = 2 |
| `dynamic_move_box_a` | 2 | Step 1: hit A at t = 2. Step 2: A is moved away, the ray hits B at t = 5 |
| `occluded_cluster_50` | 1 | 50 boxes; a front box hides the rest, 47 boxes are culled by the BVH |
| `edge_miss` | 1 | The ray hits nothing |
| `edge_tie_break` | 1 | Two boxes at the same distance |
| `edge_axis_parallel` | 2 | Ray parallel to an axis, outside the box and on its face |
| `edge_origin_inside` | 2 | The ray starts inside a box |
| `maze_sweep` | 16 | A ray sweeps through a generated 6x6 maze |
| `lidar_robot` | 150+ | A robot with a 72-ray LiDAR drives through a maze to a goal and avoids a moving obstacle |
 
Exported but not in the dropdown by default: `challenge1_tie_break`, `challenge2_parallel_axis`.
 
## Known limitations
 
- The viewer is tested in the Godot editor on Windows. Mac and exported builds are not tested yet.
- The viewer replays results computed in advance by Java; it does not run Java.
- `lidar_robot` and `maze_sweep` depend on a fixed random seed; changing a seed or a size changes the scenario.
 
