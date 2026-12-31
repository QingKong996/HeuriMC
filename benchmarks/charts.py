import csv
import json
import logging
import math
import tempfile
from collections import defaultdict
from pathlib import Path

import numpy as np
from matplotlib.collections import LineCollection
from matplotlib.colors import LinearSegmentedColormap
from matplotlib.figure import Figure
from matplotlib.ticker import MaxNLocator, PercentFormatter


PAPER = "#f8f9f5"
INK = "#142f31"
MUTED = "#526866"
GRID = "#d8e1da"
TEAL = "#04786b"
BLUE = "#325f99"
ORANGE = "#c45c24"
RED = "#a23246"
MONO = "DejaVu Sans Mono"
LOG = logging.getLogger("heurimc")
STAGE_LABELS = {
    "log": "First log",
    "three_logs": "Hold 3 logs",
    "planks": "Planks",
    "crafting_table": "Crafting table",
    "wooden_pickaxe": "Wooden pickaxe",
    "cobblestone": "Stone material",
    "stone_pickaxe": "Stone pickaxe",
    "raw_iron": "Raw iron",
    "furnace": "Furnace",
    "iron_ingot": "Iron ingot",
    "iron_pickaxe": "Iron pickaxe",
    "bucket": "Bucket",
    "diamond": "First diamond",
    "diamond_pickaxe": "Diamond pickaxe",
    "flint_and_steel": "Flint and steel",
    "water_bucket": "Water bucket",
    "obsidian": "First obsidian",
    "ten_obsidian": "10 obsidian",
    "nether": "Enter the Nether",
    "golden_boots": "Gold boots",
    "blaze_rod": "Blaze rod",
    "ender_pearl": "Ender pearl",
    "ender_eye": "Eye of Ender",
    "return_overworld": "Return to Overworld",
    "end": "Enter the End",
    "dragon_kill": "Defeat the dragon",
    "game_completion": "Game completion",
}


def heading(fig, report, title, dark=False):
    ink, accent = ("#f6faf0", "#7be4bd") if dark else (INK, TEAL)
    height = fig.get_figheight()
    top = 1 - 0.68 / height if dark else 0.933
    title_y = 1 - 1.46 / height if dark else 0.848
    fig.text(0.055, top, "HEURIMC    /    SURVIVAL SIMULATION", fontfamily=MONO,
             color=accent, fontsize=11, weight="bold")
    fig.text(0.945, top, f"v{report['version']}    ·    Minecraft {report['minecraft']}",
             color=ink, ha="right", fontfamily=MONO, fontsize=10)
    fig.text(0.055, title_y, title, color=ink, fontsize=26, weight="bold")


def metrics(fig, values):
    for x, (label, value, color) in zip((0.055, 0.302, 0.54, 0.765), values, strict=True):
        fig.text(x, 0.755, label, color=MUTED, fontsize=10.5)
        fig.text(x, 0.685, value, color=color, fontsize=18 if len(value) > 16 else 21, weight="bold")


def axes(fig, bounds, grid="y"):
    ax = fig.add_axes(bounds, facecolor="none")
    ax.spines[:].set_visible(False)
    ax.grid(axis=grid, color=GRID, linewidth=0.8)
    ax.set_axisbelow(True)
    ax.tick_params(length=0, labelcolor=MUTED, pad=7, labelsize=9)
    return ax


def save(fig, path):
    with tempfile.TemporaryDirectory(dir=path.parent) as temp:
        pending = Path(temp) / path.name
        fig.savefig(pending, dpi=160, metadata={"Software": "HeuriMC"})
        pending.replace(path)
    LOG.info("Rendered %s", path)


def world_axis(ax, episodes):
    numbers = [trial["number"] for trial in episodes]
    ax.set_xlim(0.35, len(numbers) + 0.65)
    step = math.ceil(len(numbers) / 24)
    if step > 1:
        step = 5 * math.ceil(step / 5)
        numbers = [1, *range(step, len(numbers) + 1, step)]
    ax.set_xticks(numbers)


def progress(history, path):
    latest = history[-1]
    totals = latest["totals"]
    game = totals["gameCompletion"]
    trials = latest["baseline"]["episodes"]
    height = 7.5 + 0.45 * (len(history) - 1)
    fig = Figure(figsize=(12.8, height), facecolor=PAPER)
    heading(fig, latest, "Survival in random worlds")
    metrics(fig, [
        ("Survival rate", f"{totals['survivalRate']:.1%}", TEAL),
        ("Survived / scheduled", f"{totals['survived']} / {totals['scheduled']}", INK),
        ("Deaths / run errors", f"{totals['deaths']} / {totals['errors']}", INK),
        ("Game completion", "Unmeasured" if not game["attempts"] else f"{game['rate']:.1%}", INK),
    ])
    fig.text(0.055, 0.58, "Survival by release", color=INK, fontsize=13, weight="bold")
    fig.text(0.945, 0.58, "95% Wilson intervals   ·   All scheduled worlds", color=MUTED, ha="right")
    bottom = 3.38 / height
    ax = axes(fig, [0.269, bottom, 0.486, 0.537 - bottom], "x")
    ax.set_xlim(0, 1)
    ax.set_ylim(-0.55, len(history) - 0.45)
    ax.xaxis.set_major_formatter(PercentFormatter(xmax=1, decimals=0))
    ax.set_yticks([])
    for row, report in enumerate(history):
        counts = report["totals"]
        lower, upper = counts["survivalWilson95"]
        rate = counts["survivalRate"]
        limit = report["baseline"]["settings"]["ticks"]
        ax.text(-0.44, row, f"v{report['version']}", color=INK, va="center", fontfamily=MONO, weight="bold")
        unit = "tick" if limit == 1 else "ticks"
        ax.text(-0.28, row, f"{limit:,} {unit}", color=MUTED, va="center")
        ax.hlines(row, lower, upper, color=TEAL, linewidth=3)
        ax.plot(rate, row, "o", color=TEAL, markersize=9, clip_on=False)
        ax.text(1.06, row, f"{rate:.1%}   [{lower:.1%}, {upper:.1%}]", color=INK,
                va="center", fontsize=10, fontfamily=MONO)
    fig.text(0.055, 2.65 / height, "Health by world", weight="bold", color=INK, fontsize=13)
    fig.text(0.945, 2.65 / height, f"{latest['policy']}   /   v{latest['version']}", color=MUTED, ha="right")
    ax = axes(fig, [0.086, 0.66 / height, 0.859, 1.62 / height])
    world_axis(ax, trials)
    ax.set_ylim(0, 21)
    ax.set_yticks([0, 5, 10, 15, 20])
    for trial in trials:
        x = trial["number"]
        if trial["status"] == "error":
            ax.plot(x, 0, marker="s", color=MUTED, clip_on=False)
            continue
        low, end = trial["minimumHealth"], trial["finalHealth"]
        ax.bar(x, low, width=0.59, color="#94cec1")
        ax.vlines(x, low, end, colors=ORANGE, linewidth=2.4)
        ax.plot(x, end, marker="D" if end else "x", color=TEAL if end else RED,
                markersize=3 if len(trials) > 100 else 5, clip_on=False)
    fig.text(0.055, 0.13 / height, "Bar · lowest HP     Diamond · final HP     Orange · recovery", color=MUTED, fontsize=9)
    fig.text(0.945, 0.13 / height, "×   Death      ■   Run error", ha="right", color=MUTED, fontsize=9)
    save(fig, path)


def performance(report, path):
    totals = report["totals"]
    baseline = report["baseline"]
    trials = baseline["episodes"]
    fig = Figure(figsize=(12.8, 7.5), facecolor=PAPER)
    heading(fig, report, "Simulation speed")
    metrics(fig, [
        ("Tick loop", f"{totals['loopTps']:,.1f} TPS" if totals["loopTps"] else "—", TEAL),
        ("Loop vs. 20 TPS", f"{totals['loopSpeedup']:.2f}×" if totals["loopSpeedup"] else "—", TEAL),
        ("Whole batch vs. real time", f"{totals['batchSpeedup']:.2f}×", BLUE),
        ("Batch wall time", f"{baseline['wallSeconds']:.1f} s", INK),
    ])
    pairs = report["timingPairs"]
    fig.text(0.055, 0.58, "Speed by random world", color=INK, weight="bold", fontsize=13)
    ax = axes(fig, [0.083, 0.166, 0.402 if pairs else 0.86, 0.354])
    world_axis(ax, trials)
    if pairs:
        ax.set_xticks(range(1, len(trials) + 1, math.ceil(len(trials) / 12)))
    for trial in trials:
        if trial["status"] == "error":
            continue
        x = trial["number"]
        whole = trial["ticks"] / 20 / trial["wallSeconds"]
        loop = trial["tps"] / 20
        ax.vlines(x, whole, loop, color=GRID, lw=2)
        ax.plot(x, loop, "o", color=TEAL, markersize=6.5)
        ax.plot(x, whole, "s", color=BLUE, markersize=5.5)
    ax.set_ylim(bottom=0)
    ax.axhline(1, color=MUTED, ls="--", lw=1)
    ax.yaxis.set_major_locator(MaxNLocator(6))
    ax.yaxis.set_major_formatter("{x:g}×")
    fig.text(0.055, 0.085, "●   Tick loop", color=TEAL, fontsize=10)
    fig.text(0.197, 0.085, "■   With startup and save", color=BLUE, fontsize=10)
    workers = sorted({source["workers"] for source in baseline.get("sources", [baseline])})
    worker_label = "worker" if workers == [1] else "workers"
    counts = " / ".join(map(str, workers))
    fig.text(0.055, 0.041, f"{len(trials)} worlds    ·    {counts} {worker_label}    ·    1× = 20 TPS",
             color=MUTED, fontsize=9)
    if pairs:
        fig.text(0.55, 0.58, "Paired snapshot replays", color=INK, weight="bold", fontsize=13)
        ax = axes(fig, [0.665, 0.166, 0.275, 0.354], "x")
        labels, positions = [], []
        for index, pair in enumerate(pairs):
            for offset, mode in enumerate(("realtime", "sprint")):
                batch = pair[mode]
                number = batch["snapshot"].split("/")[-1]
                position = 2.6 * index + offset
                positions.append(position)
                labels.append(f"#{number}   {mode.title()}")
                trial = batch["episodes"][0]
                if trial["status"] == "error":
                    ax.text(0, position, "Run error", va="center", color=RED)
                    continue
                wall = batch["wallSeconds"]
                loop = trial["loopSeconds"]
                ax.barh(position, loop, color=TEAL, height=0.64)
                ax.barh(position, wall - loop, left=loop, color="#c4cfda", height=0.64)
                ax.text(wall, position, f"  {wall:.1f} s", va="center", color=INK, fontsize=9)
        ax.set_yticks(positions, labels)
        ax.invert_yaxis()
        ax.set_xlim(0, ax.get_xlim()[1] * 1.15)
        ax.xaxis.set_major_locator(MaxNLocator(5))
        ax.xaxis.set_major_formatter("{x:g} s")
        fig.text(0.55, 0.085, "Green · tick loop     Gray · copy, startup and save", color=MUTED, fontsize=10)
        limits = sorted({pair["sprint"]["settings"]["ticks"] for pair in pairs})
        budget = " / ".join(f"{ticks:,}" for ticks in limits)
        fig.text(0.55, 0.041, f"{len(pairs)} pairs    ·    Limit of {budget} ticks per replay", color=MUTED, fontsize=9)
    save(fig, path)


def paths(report, source, path):
    tracks = defaultdict(list)
    with source.open(encoding="utf-8") as stream:
        for row in csv.DictReader(stream):
            tracks[int(row["episode"])].append((float(row["dx"]), float(row["dz"])))
    trials = report["baseline"]["episodes"]
    columns = min(len(trials), max(6, min(12, math.ceil(math.sqrt(len(trials))))))
    rows = math.ceil(len(trials) / columns)
    height = 3.1 + 1.86 * rows
    fig = Figure(figsize=(max(13.4, 1.85 * columns), height), facecolor="#10282d")
    heading(fig, report, f"Movement across {len(trials)} random worlds", dark=True)
    palette = LinearSegmentedColormap.from_list("travel", ["#438c9d", "#75ecd0", "#edfc86"])
    extent = max((np.ptp(track, axis=0).max() for track in tracks.values()), default=0)
    span = max(10, math.ceil((extent + 3) / 10) * 10)
    grid = fig.add_gridspec(rows, columns, left=0.055, right=0.945, bottom=0.87 / height, top=1 - 2.22 / height,
                            wspace=0.19, hspace=0.38)
    for cell, trial in zip(grid, trials):
        ax = fig.add_subplot(cell, facecolor="#18383e")
        ax.spines[:].set_visible(False)
        ax.set_xticks([])
        ax.set_yticks([])
        number = trial["number"]
        ax.set_title(f"{number:02d}", loc="left", fontfamily=MONO, color="#c8e1d8", fontsize=9.5)
        if trial["status"] == "error":
            ax.text(0.5, 0.5, "Run error", ha="center", color="#ffa580")
            continue
        points = np.asarray(tracks[number])
        ax.set_title(f"{trial['horizontalDistance']:.1f} b", loc="right", fontfamily=MONO,
                     color="#c8e1d8", fontsize=9.5)
        cx, cz = (points.min(axis=0) + points.max(axis=0)) / 2
        ax.set_xlim(cx - span / 2, cx + span / 2)
        ax.set_ylim(cz + span / 2, cz - span / 2)
        ax.set_aspect("equal")
        moving = np.flatnonzero((np.diff(points, axis=0) != 0).any(axis=1))
        segments = np.stack([points[moving], points[moving + 1]], axis=1)
        ax.add_collection(LineCollection(segments, cmap=palette, array=moving / max(1, len(points) - 1),
                                         norm="linear", clim=(0, 1),
                                         linewidth=1.65, capstyle="round"))
        ax.scatter(*points[0], s=24, facecolors="none", edgecolors="#ffffff", zorder=4)
        died = trial["status"] == "died"
        ax.scatter(*points[-1], s=24, marker="x" if died else "s", color="#ff967d" if died else "#edfc86", zorder=5)
    fig.text(0.055, 0.38 / height, "○  Spawn      ■  Last observation      ×  Death", color="#d9ede8", fontsize=10)
    fig.text(0.945, 0.38 / height, f"Path length in blocks    ·    Each panel spans {span} blocks    ·    North up",
             ha="right", color="#d9ede8", fontsize=10)
    save(fig, path)


def milestones(history, path):
    latest = history[-1]
    measured = [report for report in history if report["baseline"]["objective"] in STAGE_LABELS]
    if not measured:
        return
    current = measured[-1]
    batch = current["baseline"]
    totals = current["totals"]
    goal = totals["milestones"][batch["objective"]]
    height = 7.7 + 0.46 * (len(measured) - 1)
    fig = Figure(figsize=(12.8, height), facecolor=PAPER)
    heading(fig, latest, "Survival milestones by release")
    median = "—" if goal["medianTick"] is None else f'{goal["medianTick"] / 20:.1f} s'
    metrics(fig, [
        ("Objective", STAGE_LABELS[batch["objective"]], INK),
        ("Success rate", f'{goal["rate"]:.1%}', TEAL),
        ("Worlds reached", f'{goal["successes"]} / {totals["scheduled"]}', INK),
        ("Median time on success", median, BLUE),
    ])
    fig.text(0.055, 0.592, "Objective by version", color=INK, fontsize=13, weight="bold")
    fig.text(0.945, 0.592, "95% Wilson intervals   ·   All scheduled worlds", color=MUTED, ha="right")
    bottom = 3.57 / height
    ax = axes(fig, [0.405, bottom, 0.374, 0.55 - bottom], "x")
    ax.set_xlim(0, 1)
    ax.set_ylim(-0.55, len(measured) - 0.45)
    ax.xaxis.set_major_formatter(PercentFormatter(xmax=1, decimals=0))
    ax.set_yticks([])
    for row, report in enumerate(measured):
        stage = report["baseline"]["objective"]
        limit = report["baseline"]["settings"]["ticks"]
        values = report["totals"]["milestones"][stage]
        lower, upper = values["wilson95"]
        ax.text(-0.936, row, f'v{report["version"]}', va="center", color=INK, family=MONO, weight="bold")
        ax.text(-0.704, row, STAGE_LABELS[stage], va="center", color=INK)
        ax.text(-0.064, row, f"{limit / 20:g} s", ha="right", va="center", color=MUTED)
        ax.hlines(row, lower, upper, linewidth=3, color=TEAL)
        ax.plot(values["rate"], row, "o", color=TEAL, markersize=9, clip_on=False)
        label = f'{values["rate"]:.1%}   {values["successes"]}/{report["totals"]["scheduled"]}'
        ax.text(1.06, row, label, va="center", color=INK, family=MONO)
    fig.text(0.055, 2.83 / height, "Share of worlds reaching each milestone",
             color=INK, weight="bold", fontsize=13)
    fig.text(0.945, 2.83 / height, f'v{current["version"]}   ·   Simulated time at 20 TPS',
             ha="right", color=MUTED)
    ax = axes(fig, [0.093, 0.53 / height, 0.585, 1.98 / height])
    limit = batch["settings"]["ticks"] / 20
    ax.set_xlim(0, limit)
    ax.set_ylim(0, 1.02)
    ax.xaxis.set_major_formatter("{x:g} s")
    ax.yaxis.set_major_formatter(PercentFormatter(xmax=1, decimals=0))
    colors = (TEAL, BLUE, ORANGE, RED, "#745193", "#686d28")
    stages = list(totals["milestones"])
    for stage, color in zip(stages[-len(colors):], colors):
        times = sorted(trial["firstTick"][stage] / 20 for trial in batch["episodes"]
                       if stage in trial.get("firstTick", {}))
        count = len(times)
        levels = np.append(np.arange(count + 1), count) / totals["scheduled"]
        label = f"{STAGE_LABELS[stage]}   {count}/{totals['scheduled']}"
        ax.step([0, *times, limit], levels, where="post", color=color, linewidth=2.4, label=label)
    ax.legend(frameon=False, loc="center left", bbox_to_anchor=(1.05, 0.5), labelcolor=INK, labelspacing=1)
    save(fig, path)


def comparison(history, path):
    stages = [key for key in STAGE_LABELS if any(
        key in report["totals"].get("milestones", {}) for report in history
    )]
    if not stages:
        return
    rows = ["survival", *stages]
    labels = ["Survival", *(STAGE_LABELS[key] for key in stages)]
    width = max(11, 3.6 + 1.05 * len(history))
    height = 3.3 + 0.39 * len(rows)
    fig = Figure(figsize=(width, height), facecolor=PAPER)
    heading(fig, history[-1], "Milestone success across releases")
    palette = LinearSegmentedColormap.from_list("success", ("#e7f1eb", "#9bd1c1", "#197f75", "#0b4645"))
    rates = np.full((len(rows), len(history)), np.nan)
    for col, report in enumerate(history):
        totals = report["totals"]
        rates[0, col] = totals["survivalRate"]
        for row, key in enumerate(stages, 1):
            value = totals.get("milestones", {}).get(key)
            if value:
                rates[row, col] = value["rate"]
    ax = fig.add_axes([2.42 / width, 0.74 / height, 1 - 3.02 / width, 0.775 - 1.25 / height])
    ax.imshow(rates, cmap=palette, vmin=0, vmax=1, aspect="auto", interpolation="nearest")
    ax.spines[:].set_visible(False)
    ax.xaxis.tick_top()
    releases = []
    for report in history:
        settings = report["baseline"]["settings"]
        count = report["totals"]["scheduled"]
        releases.append(f'v{report["version"]}\n{count} worlds\n{settings["ticks"] / 20:g} s')
    ax.set_xticks(range(len(history)), labels=releases, color=INK, fontsize=9)
    ax.set_yticks(range(len(rows)), labels=labels, color=INK, fontsize=10)
    ax.set_xticks(np.arange(len(history) + 1) - 0.5, minor=True)
    ax.set_yticks(np.arange(len(rows) + 1) - 0.5, minor=True)
    ax.tick_params(which="both", length=0, pad=9)
    ax.grid(which="minor", color=PAPER, linewidth=2)
    for row, col in np.ndindex(rates.shape):
        rate = rates[row, col]
        if np.isnan(rate):
            ax.text(col, row, "—", color="#91a29c", ha="center", va="center")
            continue
        label = f"{rate:.0%}" if rate in (0, 1) else f"{rate:.1%}"
        ax.text(col, row, label, ha="center", va="center", fontfamily=MONO, fontsize=9.5,
                color=PAPER if rate >= 0.6 else INK, weight="bold" if col == len(history) - 1 else "normal")
    fig.text(0.055, 0.28 / height, "Share of all scheduled worlds   ·   Time limits at 20 TPS",
             color=MUTED, fontsize=9)
    fig.text(0.945, 0.28 / height, "—   Unmeasured", ha="right", color=MUTED, fontsize=9)
    save(fig, path)


def render(directory):
    releases = directory / "releases"
    reports = [json.loads(file.read_text(encoding="utf-8")) for file in releases.glob("*/summary.json")]
    if not reports:
        raise ValueError(f"No release records in {releases}")
    reports.sort(key=lambda report: tuple(map(int, report["version"].split("."))))
    latest = reports[-1]
    progress(reports, directory / "progress.png")
    milestones(reports, directory / "milestones.png")
    comparison(reports, directory / "comparison.png")
    performance(latest, directory / "performance.png")
    paths(latest, releases / latest["version"] / "tracks.csv", directory / "paths.png")


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO, format="%(message)s")
    render(Path(__file__).resolve().parent)
