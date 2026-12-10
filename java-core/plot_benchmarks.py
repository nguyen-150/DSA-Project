import os
import pandas as pd
import numpy as np
import matplotlib.pyplot as plt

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
        ("BruteForceOracle", "o", "#E06C75", "BruteForceOracle"),
        ("BVH_FrontToBack", "s", "#E5C07B", "BVH_FrontToBack (traced)"),
        ("BVH_FrontToBack_Fast", "^", "#2A9D8F", "BVH_FrontToBack_Fast"),
    ]

    for algo, marker, color, label in algos:
        sub = df_stat[df_stat["algorithm"] == algo].sort_values("box_count")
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


if __name__ == "__main__":
    base_dir = os.path.dirname(os.path.abspath(__file__))
    results_dir = os.path.join(base_dir, "..", "benchmark-results")
    static_csv = os.path.join(results_dir, "bvh_vs_oracle.csv")
    dynamic_csv = os.path.join(results_dir, "dynamic_refit_vs_rebuild.csv")

    df_stat = pd.read_csv(static_csv)
    df_dyn = pd.read_csv(dynamic_csv)

    plot_static_benchmark(df_stat, os.path.join(results_dir, "chart_bvh_vs_oracle.png"))
    plot_dynamic_benchmark(df_dyn, os.path.join(results_dir, "chart_dynamic_refit_vs_rebuild.png"))
    plot_culling_primitives(df_stat, os.path.join(results_dir, "chart_culling_primitives.png"))
    print("Exported all benchmark charts to benchmark-results/")
