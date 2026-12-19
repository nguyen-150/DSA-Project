# `challenges/` - implementation challenges and how they were handled

Each challenge in **Table 5.3 (section 5.6)** of the report has **one runnable "bug" file and one runnable "fix" file**.
How to read them: run the `_Bug` file to see the problem happen, then run the `_Fix` file to see the same situation handled correctly.
All code is in English. Comments are in Vietnamese and explain every step for readers outside the field.

## How to run

From the `java-core/` folder (JDK 17 or newer):

```bash
javac -encoding UTF-8 -d out *.java challenges/*.java
java -cp out RunAllChallenges             # run every demo in a row
java -cp out Challenge2_ParallelAxis_Bug  # or run a single file
java -cp out ChallengeScenarioRunner      # export data for the Godot viewer (see below)
```

If the compile command prints nothing, every file compiles. A sample run is saved in `sample_output.txt`.
Timing numbers (Challenge 4) and the ratios in Challenge 3 depend on the machine.

## Overview (ordered by impact when the problem is hit)

| Rank | # | Challenge | Bug / fix files | How the bug is reproduced | Where the fix lives (real code) |
|---|---|---|---|---|---|
| 1 | 2 | Ray parallel to an axis and lying exactly on a box face (`0 * Infinity = NaN`) | `Challenge2_ParallelAxis_Bug/Fix` + `BVHPicker_Bug2` | Copy of `BVHPicker` with the parallel-axis check removed | `Ray` (infinite invD), `BVHPicker.intersectSlab`, `AABB.slabAxis/slabFarAxis` |
| 2 | 1 | Two boxes at the same distance (tie) | `Challenge1_TieBreak_Bug/Fix` + `BVHPicker_Bug1` | Copy of `BVHPicker` with the tie-break branch removed | `BruteForcePicker.TIE_EPS`, `BVHPicker.traverseFast/traverseTrace` |
| 3 | 4 | Unfair timing | `Challenge4_FairTiming_Bug/Fix` | Timing `pick()` (traced, O(N)) instead of `pickFast()` | `BVHPicker.pickFast`, `BruteForcePicker.pickFast`, `BenchmarkRunner` |
| 4 | 3 | Tree quality loss after updates | `Challenge3_TreeDegradation_Bug/Fix` | Refit only, `inflationLimit = infinity` | `BVHPicker` (`builtArea`, `refitUpward`, `inflationLimit`) |

Support files: `ChallengeUtil.java` (shared helpers), `BVHPicker_Bug1.java` and `BVHPicker_Bug2.java`
(copies with a deliberate error), `ChallengeScenarioRunner.java` (Godot export), `RunAllChallenges.java`.

### What each challenge shows (measured results)

- **Challenge 2.** A ray on the top face of a box is reported as a miss by the BVH without the check, while the oracle reports a hit.
  On 2000 random face-grazing rays the buggy BVH disagrees with the oracle on 1916 rays; the real BVH disagrees on none.
- **Challenge 1.** Without the tie-break, the answer depends on the insertion order of the boxes: `box_B` for the order (B, A),
  `box_A` for (A, B), although the geometry is identical. With the tie-break, both orders and both build strategies return `box_A`.
- **Challenge 4.** Timing the traced `pick()` makes the BVH look only a few times faster than brute force, because `pick()` also scans
  all N boxes to build the "skipped" list. With `pickFast()` the speed-up grows with N.
- **Challenge 3.** With refit only, after 2000 large moves each ray tests about 181 boxes on average instead of about 15 for a fresh tree,
  while all answers stay correct. With `inflationLimit = 2.0` the tree stays close to a fresh rebuild, at the price of many rebuilds
  (1877 here). For small moves (0.75 per axis, like the dynamic benchmark) the tree barely degrades and the protection never fires.

## About the "bug" files (stated plainly, so the report stays honest)

- `BVHPicker_Bug1.java` and `BVHPicker_Bug2.java` are **verbatim copies** of `BVHPicker.java`. They differ only at the places marked
  `BUG [Challenge N]` and in the class name. Verify with `diff BVHPicker.java challenges/BVHPicker_Bug2.java`.
  They are **snapshots**: if `BVHPicker.java` changes later, regenerate the copies.
- They are **"switch the protection off" experiments** (remove exactly the handling code and observe what happens),
  not the real history of the project's code.
- Challenges 3 and 4 need no copied code because the problem lies in **how the code is configured or measured**, not in the algorithm.
- The verdict lines ("BUG REPRODUCED", "FIXED") are **computed by the programs** from real results, not hard-coded.

## Showing Challenges 1 and 2 in the Godot viewer

1. Run `java -cp out ChallengeScenarioRunner` (from `java-core/`). It creates `shared-data/scenarios/challenge1_tie_break/` and
   `challenge2_parallel_axis/`, two steps each. If a bug no longer reproduces, the program stops with an `AssertionError`
   instead of exporting untrue data.
2. Add both names to the `SCENARIOS` array in `godot-client/scripts/DemoController.gd`:
   `"challenge1_tie_break", "challenge2_parallel_axis"`.
3. Open Godot, pick the scenario and press **Next step**: step 1 is the buggy version (`Oracle Match: FALSE`),
   step 2 is the fixed version (`TRUE`).

Limitation: `ray_result.json` stores only the BVH result, not the oracle's answer, so in the buggy step the viewer reports `FALSE`
but does not draw the correct box. Point at step 2 to show the comparison. Challenges 3 and 4 are not suited to a single ray;
use the chart `chart_dynamic_refit_vs_rebuild.png` and the tables instead.

## VS Code: "cannot find symbol" errors

The core classes (`AABB`, `Ray`, `PickingResult`, ...) have no `package` line, so they live in the default package.
The VS Code Java extension does not connect files in a sub-folder to the default package of the parent folder
and reports red errors even though `javac` compiles everything. Create `.vscode/settings.json` at the repository root:

```json
{
  "java.project.sourcePaths": ["java-core", "java-core/challenges"]
}
```

then run "Java: Clean Java Language Server Workspace" from the Command Palette. These errors come from the editor only;
the command line above is the reference. (`.vscode/` is git-ignored, so this setting stays on your machine.)

## Notes to add to the existing code (one line each, no logic change)

The existing files were not modified. To let a reader follow the trail from the code to this folder, add:

| File | Location | Suggested comment |
|---|---|---|
| `BruteForcePicker.java` | the `TIE_EPS = 1e-6` line | `// [Challenge 1] tie tolerance shared with the BVH; on a tie the smaller id wins` |
| `BruteForcePicker.java` | the `else if (Math.abs(hitT - bestT) <= EPS ...` branch | `// [Challenge 1] tie-break: smaller id wins` |
| `BVHPicker.java` | the same `else if` branch in `traverseFast` and `traverseTrace` | `// [Challenge 1] same tie-break as the oracle` |
| `Ray.java` | the lines assigning `invDx/invDy/invDz` | `// [Challenge 2] direction 0 -> infinity = marks a parallel axis` |
| `BVHPicker.java` | the three `Double.isInfinite(invD...)` blocks in `intersectSlab` | `// [Challenge 2] parallel axis: only check that the origin lies in [min, max], avoids 0*Infinity=NaN` |
| `AABB.java` | `if (dir == 0.0)` in `slabAxis`, `slabFarAxis` | `// [Challenge 2] the oracle handles a parallel axis with the same closed-boundary rule` |
| `BVHPicker.java` | the `if (Double.isFinite(inflationLimit) ...` block in `refitUpward` | `// [Challenge 3] parent box inflated past the limit -> request a rebuild` |
| `BVHPicker.java`, `BruteForcePicker.java` | the `pickFast` methods | `// [Challenge 4] untraced version, used for fair timing` |