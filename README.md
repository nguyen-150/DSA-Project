# B13: Fast Object Picking in 3D Scenes

DSA course project (Track B: Algorithms Behind Real Systems).
Java Core computes ray picking (brute-force oracle and BVH); Godot 4 renders the results from JSON files.

## Structure
- java-core/: Java implementation (Member 1)
- godot-client/: Godot 4 visualization (Member 2)
- shared-data/: JSON files exchanged between the two
- benchmark-results/: benchmark CSV files and charts
- report/: technical report

## Requirements
- JDK: 17 or newer (developed and verified with OpenJDK 21; the code uses `switch` arrow-syntax, Java 14+)
- Godot: 4.x (the Godot client was built with 4.6.3)
- Python 3 with `pandas`, `numpy`, `matplotlib` (only for `plot_benchmarks.py`)

## How to run
1. **Compile Java Core**
   ```bash
   cd java-core
   javac -d out *.java
   ```

2. **Run the edge-case unit tests (`EdgeCaseTests`)**
   ```bash
   java -cp out EdgeCaseTests
   ```
   Six edge-case groups (miss, tie-break, axis-parallel ray outside the slab, axis-parallel ray lying exactly on a box face,
   origin inside/on a box, `tMax` cut-off / box behind the origin), each checked against hard-coded expected values on
   `BruteForcePicker` and on the BVH (median and SAH builds, traced and fast queries). Exits with code 1 on any failure.

3. **Run Correctness & Oracle Verification (`Main`)**
   ```bash
   java -cp out Main
   ```
   Runs randomized fuzz tests against `BruteForcePicker`, face-grazing ray fuzz (2,000 rays per build strategy), and the
   acceptance dynamic check (500 boxes, 200 `add` / `move` / `remove` operations, 20 rays checked after every operation).

4. **Generate Step-Based Scenarios for Godot (`ScenarioRunner`)**
   ```bash
   java -cp out ScenarioRunner
   ```
   Exports static and multi-step dynamic scenes (`step_1`, `step_2`, ...) into `shared-data/scenarios/` with ray hit/miss results (`t: null` on miss) and traversal/culling metrics. It also calls `EdgeCaseRunner`, which writes `edge_miss`, `edge_tie_break`, `edge_axis_parallel` and `edge_origin_inside` (run `java -cp out EdgeCaseRunner` to export only these).

5. **Run Performance Benchmarks (`BenchmarkRunner`)**
   ```bash
   java -cp out BenchmarkRunner
   ```
   Writes four CSV files to `benchmark-results/` (about one minute):
   - `bvh_vs_oracle.csv`: static queries, `1,000` to `100,000` boxes (`BruteForceOracle`, `BruteForce_Fast`, `BVH_FrontToBack`, `BVH_FrontToBack_Fast`).
   - `dynamic_refit_vs_rebuild.csv`: `RefitOnly`, `FullRebuild`, `RefitInflation2x` (refit + rebuild only when a parent box inflates 2x), with `tree_cost` and `rebuilds`.
   - `memory_usage.csv`: build time, retained heap (scene and BVH), peak heap, node count, depth, SAH `tree_cost` for the `MEDIAN` and `SAH` builds.
   - `distributions_worst_case.csv`: uniform, clustered, grid with face-grazing rays, nested overlap, coplanar ties (true worst case), all-miss rays.

6. **Generate Benchmark Charts (`plot_benchmarks.py`)**
   ```bash
   python3 plot_benchmarks.py
   ```
   Reads the CSV files in `benchmark-results/`, writes the PNG charts to `benchmark-results/charts/` and copies them to `report/images/`.

---

## Measurement methodology (fairness notes)

- `BruteForceOracle` and `BVH_FrontToBack` build id lists for visualisation (the BVH one also builds the full `skipped_box_ids` list in O(N)). That bookkeeping is part of their timing, so they are **not** a fair pair.
- The fair comparison is `BruteForce_Fast` vs `BVH_FrontToBack_Fast`: both skip all bookkeeping and use the same tie-break rule, and all runs include a JIT warm-up phase. Quote speed-ups from this pair; the traced rows are for the visualiser data.
- Brute force and BVH share one tie tolerance, `BruteForcePicker.TIE_EPS = 1e-6`.
- Memory: `scene_mb` and `bvh_mb` are retained heap measured after forced GC (they carry a few hundred KB of noise at 1k boxes); `peak_heap_mb` sums the peak of every heap pool, so it is an upper bound.
- `coplanar_ties` is the true worst case: every box has the same front face, so every box hits at the same `t` and nothing can be culled. The BVH then tests all N boxes and is slower than brute force by its traversal overhead.

---

## Key Benchmark Highlights

> The figures below were measured before `BruteForce_Fast` existed, so the speed-ups are against the traced baselines. After re-running `BenchmarkRunner`, quote the `BruteForce_Fast` vs `BVH_FrontToBack_Fast` numbers instead.

- **100% Oracle Accuracy (`oracle_match_rate = 1.0`):** Every BVH query and dynamic update configuration matches the exact hit object and ray parameter $t$ of `BruteForceOracle`.
- **Static Ray-Picking (`100,000` boxes):**
  - `BVH_FrontToBack_Fast` (`pickFast`) averages **$0.0070\text{ ms}$** ($P_{95} = 0.0161\text{ ms}$), achieving a **~110.7x** speedup over `BruteForceOracle` ($0.7804\text{ ms}$) and **~196.8x** speedup over traced traversal ($1.3872\text{ ms}$).
  - Spatial culling limits primitive intersection tests to an average of **$6.82\text{–}9.35$ boxes per ray** regardless of scene scale (`1k` to `100k`).
- **Dynamic Scene Updates (`100,000` boxes):**
  - `RefitOnly` updates bounding volumes in **$0.0015\text{ ms}$** on average compared to **$251.83\text{ ms}$** for `FullRebuild` (**~167,889x** faster), highlighting the trade-off between update latency and tree quality.
