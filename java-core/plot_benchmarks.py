import os
import shutil
import pandas as pd
import numpy as np
import matplotlib.pyplot as plt

LIDAR_DYN_ROBOTS = 10   # khớp LIDAR_DYNAMIC_ROBOTS trong BenchmarkRunner.java

plt.rcParams["axes.edgecolor"] = "#CCCCCC"
plt.rcParams["axes.linewidth"] = 0.8


def format_box_labels(boxes):
    return [f"{b // 1000}k" if b >= 1000 else str(b) for b in boxes]


def plot_static_benchmark(df_stat, out_path):
    boxes = sorted(df_stat["box_count"].unique())
    labels = format_box_labels(boxes)
    x = np.arange(len(boxes))

    fig, (ax1, ax2) = plt.subplots(1, 2, figsize=(12.5, 4.8), dpi=300)
    algos = [
        ("BruteForceOracle", "o", "#E06C75", "BruteForceOracle (traced, +O(N) Logging)"),
        ("BruteForce_Fast", "D", "#B5495B", "BruteForce_Fast (fair baseline)"),
        ("BVH_FrontToBack", "s", "#E5C07B", "BVH_FrontToBack (traced)"),
        ("BVH_FrontToBack_Fast", "^", "#2A9D8F", "BVH_FrontToBack_Fast"),
    ]

    for algo, marker, color, label in algos:
        sub = df_stat[df_stat["algorithm"] == algo].sort_values("box_count")
        if sub.empty:
            continue   # CSV cũ chưa có BruteForce_Fast
        ax1.plot(x, sub["avg_ms"], marker=marker, linewidth=2.2, markersize=7, color=color, label=label)
        ax2.plot(x, sub["p95_ms"], marker=marker, linewidth=2.2, markersize=7, color=color, label=label)

    specs = [
        (ax1, "Average Ray-Picking Latency (avg_ms)", "Average Time (ms - log scale)"),
        (ax2, "P95 Ray-Picking Latency (p95_ms)", "P95 Latency (ms - log scale)"),
    ]
    for ax, title, ylabel in specs:
        ax.set_yscale("log")
        ax.set_xticks(x)
        ax.set_xticklabels(labels, fontsize=10)
        ax.set_xlabel("Scene Box Count", fontsize=10, fontweight="bold")
        ax.set_ylabel(ylabel, fontsize=10, fontweight="bold")
        ax.set_title(title, fontsize=11.5, fontweight="bold", pad=10)
        ax.grid(True, which="both", linestyle="--", linewidth=0.5, alpha=0.6)
        ax.legend(frameon=True, facecolor="white", edgecolor="#DDDDDD", fontsize=8.5, loc="upper left")

    plt.tight_layout()
    plt.savefig(out_path, dpi=300)
    plt.close()


def plot_dynamic_benchmark(df_dyn, out_path):
    boxes = sorted(df_dyn["box_count"].unique())
    labels = format_box_labels(boxes)
    x = np.arange(len(boxes))
    width = 0.34

    refit_sub = df_dyn[df_dyn["mode"] == "RefitOnly"].sort_values("box_count")
    rebuild_sub = df_dyn[df_dyn["mode"] == "FullRebuild"].sort_values("box_count")

    fig, ax = plt.subplots(figsize=(8.2, 4.8), dpi=300)
    rects1 = ax.bar(x - width / 2, refit_sub["avg_update_ms"], width, label="RefitOnly", color="#2A9D8F")
    rects2 = ax.bar(x + width / 2, rebuild_sub["avg_update_ms"], width, label="FullRebuild", color="#3D5A80")

    ax.set_yscale("log")
    max_val = max(rebuild_sub["avg_update_ms"].max(), refit_sub["avg_update_ms"].max())
    ax.set_ylim(0.0005, max_val * 4)
    ax.set_xticks(x)
    ax.set_xticklabels(labels, fontsize=10.5)
    ax.set_xlabel("Scene Box Count", fontsize=10.5, fontweight="bold", labelpad=8)
    ax.set_ylabel("Average Update Time (ms - log scale)", fontsize=10.5, fontweight="bold", labelpad=8)
    ax.set_title("Dynamic Update Cost: RefitOnly vs FullRebuild", fontsize=12.5, fontweight="bold", pad=12)
    ax.grid(True, axis="y", which="both", linestyle="--", linewidth=0.5, alpha=0.6)
    ax.legend(frameon=True, facecolor="white", edgecolor="#DDDDDD", fontsize=9.5, loc="upper left")

    for rect in rects1:
        h = rect.get_height()
        ax.annotate(
            f"{h:.4f}",
            xy=(rect.get_x() + rect.get_width() / 2, h),
            xytext=(0, 4),
            textcoords="offset points",
            ha="center",
            va="bottom",
            fontsize=8.5,
            fontweight="bold",
            color="#2A9D8F",
        )

    for rect in rects2:
        h = rect.get_height()
        ax.annotate(
            f"{h:.2f}",
            xy=(rect.get_x() + rect.get_width() / 2, h),
            xytext=(0, 4),
            textcoords="offset points",
            ha="center",
            va="bottom",
            fontsize=8.5,
            fontweight="bold",
            color="#3D5A80",
        )

    plt.tight_layout()
    plt.savefig(out_path, dpi=300)
    plt.close()


def plot_culling_primitives(df_stat, out_path):
    boxes = sorted(df_stat["box_count"].unique())
    labels = format_box_labels(boxes)
    x = np.arange(len(boxes))
    width = 0.34

    bf_sub = df_stat[df_stat["algorithm"] == "BruteForceOracle"].sort_values("box_count")
    bvh_sub = df_stat[df_stat["algorithm"] == "BVH_FrontToBack_Fast"].sort_values("box_count")

    fig, ax = plt.subplots(figsize=(8.2, 4.8), dpi=300)
    ax.bar(x - width / 2, bf_sub["avg_tested_primitives"], width, label="BruteForce tested primitives", color="#E06C75")
    rects_bvh = ax.bar(x + width / 2, bvh_sub["avg_tested_primitives"], width, label="BVH tested primitives", color="#2A9D8F")

    ax.set_yscale("log")
    ax.set_ylim(1, bf_sub["avg_tested_primitives"].max() * 4)
    ax.set_xticks(x)
    ax.set_xticklabels(labels, fontsize=10.5)
    ax.set_xlabel("Scene Box Count", fontsize=10.5, fontweight="bold", labelpad=8)
    ax.set_ylabel("Average Tested Primitives per Ray (log scale)", fontsize=10.5, fontweight="bold", labelpad=8)
    ax.set_title("Culling Efficiency: Average Tested Primitives per Ray", fontsize=12.5, fontweight="bold", pad=12)
    ax.grid(True, axis="y", which="both", linestyle="--", linewidth=0.5, alpha=0.6)
    ax.legend(frameon=True, facecolor="white", edgecolor="#DDDDDD", fontsize=9.5, loc="upper left")

    for rect in rects_bvh:
        h = rect.get_height()
        ax.annotate(
            f"{h:.2f}",
            xy=(rect.get_x() + rect.get_width() / 2, h),
            xytext=(0, 4),
            textcoords="offset points",
            ha="center",
            va="bottom",
            fontsize=8.5,
            fontweight="bold",
            color="#2A9D8F",
        )

    plt.tight_layout()
    plt.savefig(out_path, dpi=300)
    plt.close()


def plot_distributions(df, out_path, box_count=100000):
    sub = df[df["box_count"] == box_count]
    dists = list(dict.fromkeys(sub["distribution"]))
    algos = [
        ("BruteForce_Fast", "#E06C75"),
        ("BVH_Median_Fast", "#2A9D8F"),
        ("BVH_SAH_Fast", "#3D5A80"),
    ]
    x = np.arange(len(dists))
    width = 0.26

    fig, ax = plt.subplots(figsize=(11, 4.8), dpi=300)
    for i, (algo, color) in enumerate(algos):
        vals = [sub[(sub["distribution"] == d) & (sub["algorithm"] == algo)]["avg_ms"].iloc[0] for d in dists]
        ax.bar(x + (i - 1) * width, vals, width, label=algo, color=color)

    ax.set_yscale("log")
    ax.set_xticks(x)
    ax.set_xticklabels(dists, fontsize=9.5)
    ax.set_xlabel("Scene distribution", fontsize=10.5, fontweight="bold")
    ax.set_ylabel("Average query time (ms - log scale)", fontsize=10.5, fontweight="bold")
    ax.set_title(f"Distributions and worst case ({box_count // 1000}k boxes)", fontsize=12.5, fontweight="bold", pad=12)
    ax.grid(True, axis="y", which="both", linestyle="--", linewidth=0.5, alpha=0.6)
    ax.set_ylim(top=ax.get_ylim()[1] * 8)
    ax.legend(frameon=True, facecolor="white", edgecolor="#DDDDDD", fontsize=9.5, loc="upper center", ncol=3)
    plt.tight_layout()
    plt.savefig(out_path, dpi=300)
    plt.close()


def plot_memory_build(df, out_path):
    boxes = sorted(df["box_count"].unique())
    labels = format_box_labels(boxes)
    x = np.arange(len(boxes))
    width = 0.34
    colors = {"MEDIAN": "#2A9D8F", "SAH": "#3D5A80"}

    fig, (ax1, ax2) = plt.subplots(1, 2, figsize=(12.5, 4.8), dpi=300)
    for i, strat in enumerate(["MEDIAN", "SAH"]):
        sub = df[df["strategy"] == strat].sort_values("box_count")
        ax1.bar(x + (i - 0.5) * width, sub["peak_heap_mb"], width, label=f"{strat} (peak heap)", color=colors[strat])
        ax2.bar(x + (i - 0.5) * width, sub["build_ms"], width, label=strat, color=colors[strat])

    for ax, title, ylabel in [
        (ax1, "Peak heap during build + 200 queries", "MB (upper bound)"),
        (ax2, "BVH build time", "ms (log scale)"),
    ]:
        ax.set_xticks(x)
        ax.set_xticklabels(labels)
        ax.set_xlabel("Scene Box Count", fontsize=10, fontweight="bold")
        ax.set_ylabel(ylabel, fontsize=10, fontweight="bold")
        ax.set_title(title, fontsize=11.5, fontweight="bold", pad=10)
        ax.grid(True, axis="y", which="both", linestyle="--", linewidth=0.5, alpha=0.6)
        ax.legend(frameon=True, facecolor="white", edgecolor="#DDDDDD", fontsize=9)
    ax2.set_yscale("log")
    plt.tight_layout()
    plt.savefig(out_path, dpi=300)
    plt.close()


def format_rate(v):
    if v >= 1e6:
        return f"{v / 1e6:.1f}M"
    if v >= 1e3:
        return f"{v / 1e3:.0f}k"
    return f"{v:.0f}"


def plot_lidar_throughput(df, out_path, robots=10, moving=10):
    """Thông lượng chùm tia lidar (72 tia/robot): trái = tĩnh (BruteForce_Fast vs BVH), phải = động (refit vs rebuild)."""
    fig, (ax1, ax2) = plt.subplots(1, 2, figsize=(12.5, 4.8), dpi=300)
    width = 0.34

    static = df[(df["mode"] == "static") & (df["robots"] == robots)]
    boxes = sorted(static["box_count"].unique())
    labels = format_box_labels(boxes)
    x = np.arange(len(boxes))
    for i, (algo, color, label) in enumerate([
        ("BruteForce_Fast", "#E06C75", "BruteForce_Fast"),
        ("BVH_FrontToBack_Fast", "#2A9D8F", "BVH_FrontToBack_Fast"),
    ]):
        sub = static[static["algorithm"] == algo].sort_values("box_count")
        rects = ax1.bar(x + (i - 0.5) * width, sub["rays_per_sec"], width, label=label, color=color)
        for rect in rects:
            h = rect.get_height()
            ax1.annotate(format_rate(h), xy=(rect.get_x() + rect.get_width() / 2, h), xytext=(0, 4),
                         textcoords="offset points", ha="center", va="bottom", fontsize=8.5,
                         fontweight="bold", color=color)
    ax1.set_title(f"Lidar throughput, static scene ({robots} robots x 72 rays)", fontsize=11.5, fontweight="bold", pad=10)

    dyn = df[(df["mode"] == "dynamic") & (df["moving_obstacles"] == moving)]
    boxes_d = sorted(dyn["box_count"].unique())
    labels_d = format_box_labels(boxes_d)
    xd = np.arange(len(boxes_d))
    for i, (algo, color, label) in enumerate([
        ("BVH_Rebuild", "#3D5A80", "Rebuild every move"),
        ("BVH_Refit", "#2A9D8F", "Refit only"),
    ]):
        sub = dyn[dyn["algorithm"] == algo].sort_values("box_count")
        rects = ax2.bar(xd + (i - 0.5) * width, sub["rays_per_sec"], width, label=label, color=color)
        for rect in rects:
            h = rect.get_height()
            ax2.annotate(format_rate(h), xy=(rect.get_x() + rect.get_width() / 2, h), xytext=(0, 4),
                         textcoords="offset points", ha="center", va="bottom", fontsize=8.5,
                         fontweight="bold", color=color)
    ax2.set_title(f"With {moving} moving obstacles per frame ({LIDAR_DYN_ROBOTS} robots)", fontsize=11.5, fontweight="bold", pad=10)

    for ax, xs, lbs in [(ax1, x, labels), (ax2, xd, labels_d)]:
        ax.set_yscale("log")
        ax.set_xticks(xs)
        ax.set_xticklabels(lbs, fontsize=10)
        ax.set_xlabel("Scene Box Count", fontsize=10, fontweight="bold")
        ax.set_ylabel("Rays per second (log scale)", fontsize=10, fontweight="bold")
        ax.grid(True, axis="y", which="both", linestyle="--", linewidth=0.5, alpha=0.6)
        ax.set_ylim(top=ax.get_ylim()[1] * 4)
        ax.legend(frameon=True, facecolor="white", edgecolor="#DDDDDD", fontsize=9, loc="upper right")

    plt.tight_layout()
    plt.savefig(out_path, dpi=300)
    plt.close()


def export(fig_fn, data, name, charts_dir, images_dir):
    """Lưu vào benchmark-results/charts/ và sao chép sang report/images/ để báo cáo dùng."""
    out = os.path.join(charts_dir, name)
    fig_fn(data, out)
    if os.path.isdir(images_dir):
        shutil.copyfile(out, os.path.join(images_dir, name))
    print("  exported", name)


if __name__ == "__main__":
    base_dir = os.path.dirname(os.path.abspath(__file__))
    results_dir = os.path.join(base_dir, "..", "benchmark-results")
    charts_dir = os.path.join(results_dir, "charts")
    images_dir = os.path.join(base_dir, "..", "report", "images")
    os.makedirs(charts_dir, exist_ok=True)

    df_stat = pd.read_csv(os.path.join(results_dir, "bvh_vs_oracle.csv"))
    df_dyn = pd.read_csv(os.path.join(results_dir, "dynamic_refit_vs_rebuild.csv"))
    print("Exporting charts to benchmark-results/charts/ and report/images/")
    export(plot_static_benchmark, df_stat, "chart_bvh_vs_oracle.png", charts_dir, images_dir)
    export(plot_dynamic_benchmark, df_dyn, "chart_dynamic_refit_vs_rebuild.png", charts_dir, images_dir)
    export(plot_culling_primitives, df_stat, "chart_culling_primitives.png", charts_dir, images_dir)

    dist_csv = os.path.join(results_dir, "distributions_worst_case.csv")
    if os.path.exists(dist_csv):
        export(plot_distributions, pd.read_csv(dist_csv), "chart_distributions_worst_case.png", charts_dir, images_dir)
    mem_csv = os.path.join(results_dir, "memory_usage.csv")
    if os.path.exists(mem_csv):
        export(plot_memory_build, pd.read_csv(mem_csv), "chart_memory_build.png", charts_dir, images_dir)
    lidar_csv = os.path.join(results_dir, "lidar_throughput.csv")
    if os.path.exists(lidar_csv):
        export(plot_lidar_throughput, pd.read_csv(lidar_csv), "chart_lidar_throughput.png", charts_dir, images_dir)
