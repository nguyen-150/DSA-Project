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
- JDK: TBD
- Godot: 4.x (exact version TBD)
1. **Compile Java Core**
   ```bash
   cd java-core
   javac -d out *.java
   ```

2. **Run Correctness & Oracle Verification (`Main`)**
   ```bash
   java -cp out Main
   ```
   Runs unit tests, randomized fuzz tests against `BruteForcePicker`, and dynamic update (`add` / `move` / `remove`) verification.

3. **Generate Step-Based Scenarios for Godot (`ScenarioRunner`)**
   ```bash
   java -cp out ScenarioRunner
   ```
   Exports static and multi-step dynamic scenes (`step_1`, `step_2`, ...) into `shared-data/scenarios/` with ray hit/miss results (`t: null` on miss) and traversal/culling metrics.

4. **Run Performance Benchmarks (`BenchmarkRunner`)**
   ```bash
   java -cp out BenchmarkRunner
   ```
   Evaluates static ray-picking (`BruteForceOracle`, `BVH_FrontToBack`, `BVH_FrontToBack_Fast`) and dynamic updates (`RefitOnly` vs. `FullRebuild`) across scene scales from `1,000` to `100,000` boxes, writing results to `benchmark-results/`.

5. **Generate Benchmark Charts (`plot_benchmarks.py`)**
   ```bash
   python3 plot_benchmarks.py
   ```
   Reads the CSV files in `benchmark-results/` and exports high-resolution PNG charts (`chart_bvh_vs_oracle.png`, `chart_dynamic_refit_vs_rebuild.png`, `chart_culling_primitives.png`).

---

## Key Benchmark Highlights

- **100% Oracle Accuracy (`oracle_match_rate = 1.0`):** Every BVH query and dynamic update configuration matches the exact hit object and ray parameter $t$ of `BruteForceOracle`.
- **Static Ray-Picking (`100,000` boxes):**
  - `BVH_FrontToBack_Fast` (`pickFast`) averages **$0.0070\text{ ms}$** ($P_{95} = 0.0161\text{ ms}$), achieving a **~110.7x** speedup over `BruteForceOracle` ($0.7804\text{ ms}$) and **~196.8x** speedup over traced traversal ($1.3872\text{ ms}$).
  - Spatial culling limits primitive intersection tests to an average of **$6.82\text{–}9.35$ boxes per ray** regardless of scene scale (`1k` to `100k`).
- **Dynamic Scene Updates (`100,000` boxes):**
  - `RefitOnly` updates bounding volumes in **$0.0015\text{ ms}$** on average compared to **$251.83\text{ ms}$** for `FullRebuild` (**~167,889x** faster), highlighting the trade-off between update latency and tree quality.
