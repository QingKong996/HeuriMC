import csv
import json
import logging
import math
import tempfile
from itertools import groupby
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
    workers = baseline["workers"]
    worker_label = "worker" if workers == 1 else "workers"
    fig.text(0.055, 0.041, f"{len(trials)} worlds    ·    Up to {workers} {worker_label}    ·    1× = 20 TPS",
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
    tracks = {}
    with source.open(encoding="utf-8") as stream:
        for number, rows in groupby(csv.DictReader(stream), key=lambda row: int(row["episode"])):
            tracks[number] = np.fromiter(((float(row["dx"]), float(row["dz"])) for row in rows),
                                         dtype=(np.float64, 2))
    trials = report["baseline"]["episodes"]
    columns = min(len(trials), max(6, min(12, math.ceil(math.sqrt(len(trials))))))
    rows = math.ceil(len(trials) / columns)
    height = 3.1 + 1.86 * rows
    fig = Figure(figsize=(max(13.4, 1.85 * columns), height), facecolor="#10282d")
    heading(fig, report, f"Movement across {len(trials)} random worlds", dark=True)
    palette = LinearSegmentedColormap.from_list("travel", ["#438c9d", "#75ecd0", "#edfc86"])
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
        span = max(12, np.ptp(points, axis=0).max() * 1.32)
        ax.set_xlim(cx - span / 2, cx + span / 2)
        ax.set_ylim(cz + span / 2, cz - span / 2)
        ax.set_aspect("equal")
        # Keep every coordinate, grouping adjacent segments that use the same palette entry.
        length = len(points) - 1
        if length:
            edges = np.linspace(0, length, min(length, palette.N) + 1, dtype=int)
            segments = [points[start:end + 1] for start, end in zip(edges, edges[1:])]
            ax.add_collection(LineCollection(segments, cmap=palette, array=edges[:-1] / length,
                                             norm="linear", clim=(0, 1), linewidth=1.65,
                                             capstyle="round", joinstyle="round"))
        ax.scatter(*points[0], s=24, facecolors="none", edgecolors="#ffffff", zorder=4)
        died = trial["status"] == "died"
        ax.scatter(*points[-1], s=24, marker="x" if died else "s", color="#ff967d" if died else "#edfc86", zorder=5)
        unit = 10 ** math.floor(math.log10(span * 0.3))
        scale = max(step * unit for step in (1, 2, 5) if step * unit <= span * 0.3)
        ax.plot([0.06, 0.06 + scale / span], [0.065, 0.065], transform=ax.transAxes, color="#96b5b9", lw=1.2)
        ax.text(0.09 + scale / span, 0.065, f"{scale:g} b", color="#b5cdcf",
                fontsize=7, transform=ax.transAxes, va="center", fontfamily=MONO)
    fig.text(0.055, 0.38 / height, "○  Spawn      ■  Last observation      ×  Death", color="#d9ede8", fontsize=10)
    fig.text(0.945, 0.38 / height, "Path length in blocks    ·    Individual scales    ·    North up",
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


def nether_entry(history, path):
    from record import interval

    releases = [report for report in history if "nether" in report["totals"].get("milestones", {})]
    if len(releases) < 2:
        return
    limit = min(report["baseline"]["settings"]["ticks"] for report in releases)
    colors = (TEAL, BLUE, ORANGE, "#745193", RED, "#686d28")
    height = max(7.1, 3.7 + 0.75 * len(releases))
    fig = Figure(figsize=(12.8, height), facecolor=PAPER)
    heading(fig, history[-1], "Time to first Nether entry")
    fig.text(0.055, 0.763, f"First {limit:,} ticks of every world", color=INK, weight="bold", fontsize=13)
    fig.text(0.945, 0.763, "Same time limit across releases", ha="right", color=MUTED, fontsize=11)
    ax = axes(fig, [0.094, 0.18, 0.495, 0.485])
    ax.set_xlim(0, limit / 1200)
    ax.set_xticks(np.linspace(0, limit / 1200, 6))
    ax.xaxis.set_major_formatter("{x:g} min")
    ax.yaxis.set_major_locator(MaxNLocator(6))
    ax.yaxis.set_major_formatter(PercentFormatter(xmax=1, decimals=0))
    for x, label, align in ((0.64, "Release", "left"), (0.817, "Worlds", "right"), (0.945, "Rate", "right")):
        fig.text(x, 0.656, label, color=MUTED, fontsize=10, ha=align)
    peak = 0
    for index, report in enumerate(reversed(releases)):
        trials = report["baseline"]["episodes"]
        times = sorted(tick for trial in trials if (tick := trial.get("firstTick", {}).get("nether")) is not None
                       and tick <= limit)
        count = len(times)
        total = len(trials)
        rate = count / total
        peak = max(peak, rate)
        color = colors[index] if index < len(colors) else MUTED
        ax.step([0, *(tick / 1200 for tick in times), limit / 1200],
                [0, *(n / total for n in range(1, count + 1)), rate], where="post",
                zorder=len(releases) + 2 - index, color=color, lw=2.9 if index == 0 else 1.9)
        row = 0.656 - (index + 0.8) * min(0.143, 0.46 / len(releases))
        fig.text(0.64, row, f'●  v{report["version"]}', color=color, fontsize=12, weight="bold")
        fig.text(0.817, row, f"{count}/{total}", color=INK, ha="right", fontsize=11, family=MONO)
        fig.text(0.945, row, f"{rate:.1%}", color=color, ha="right", fontsize=14, weight="bold")
        lower, upper = interval(count, total)
        fig.text(0.945, row - 0.29 / height, f"95% CI    {lower:.1%} – {upper:.1%}",
                 color=MUTED, fontsize=9.5, ha="right")
    ax.set_ylim(0, min(1.03, max(0.05, math.ceil(peak * 23) / 20)))
    fig.text(0.055, 0.064, "Cumulative share of all scheduled worlds    ·    Simulated time at 20 TPS",
             color=MUTED, fontsize=9.5)
    fig.text(0.945, 0.064, "Wilson confidence intervals", ha="right", color=MUTED, fontsize=9.5)
    save(fig, path)


def reach(report, path):
    from record import interval

    trials = report["baseline"]["episodes"]
    verified = [trial for trial in trials if trial["status"] != "error"]
    stages = report["totals"].get("milestones", {})
    if not stages or not verified:
        return
    keys = [key for key in ("log", "stone_pickaxe", "iron_ingot", "iron_pickaxe", "water_bucket",
                            "diamond", "diamond_pickaxe", "ten_obsidian", "nether", "blaze_rod",
                            "ender_pearl", "ender_eye", "end", "dragon_kill", "game_completion") if key in stages]
    if not keys:
        return
    batch = report["baseline"]
    errors = len(trials) - len(verified)
    stopped = sum(t.get("reason") == "batch_interrupted" for t in trials)
    height = max(7.6, 3.9 + len(keys) * 0.47)
    fig = Figure(figsize=(12.8, height), facecolor=PAPER)
    heading(fig, report, "Milestone reach in fresh worlds")
    metrics(fig, [
        ("All attempts", f"{len(trials):,}", INK),
        ("Verified traces", f"{len(verified):,}", TEAL),
        ("Run errors", f"{errors:,}", RED if errors else MUTED),
        ("Tick limit", f"{batch['settings']['ticks']:,}", INK),
    ])
    fig.text(0.055, 0.602, "Milestone", color=MUTED, size=10)
    fig.text(0.254, 0.602, "All attempts    /    95% Wilson interval", color=MUTED, size=10)
    for x, label in [(0.713, "Reached"), (0.826, "All attempts"), (0.945, "Verified only")]:
        fig.text(x, 0.602, label, color=MUTED, size=10, ha="right")
    ax = axes(fig, [0.254, 0.131, 0.39, 0.433], "x")
    ax.set(xlim=(0, 1), ylim=(len(keys) - 0.5, -0.5), yticks=[])
    ax.xaxis.set_major_formatter(PercentFormatter(xmax=1, decimals=0))
    for row, key in enumerate(keys):
        value = stages[key]
        count = value["successes"]
        rate = count / len(trials)
        color = TEAL if key == batch["objective"] else BLUE
        style = "bold" if key == batch["objective"] else "normal"
        ypos = 0.564 - 0.433 * (row + 0.5) / len(keys)
        fig.text(0.055, ypos, STAGE_LABELS[key], va="center", color=INK, size=11, weight=style)
        ax.barh(row, rate, color=color, alpha=0.12, height=0.55)
        lower, upper = interval(count, len(trials))
        ax.hlines(row, lower, upper, color=color, linewidth=2.4)
        ax.plot(rate, row, "o", ms=6.8, color=color, clip_on=False)
        for x, text, ink in [(0.713, str(count), INK), (0.826, f"{rate:.1%}", color),
                             (0.945, f"{count / len(verified):.1%}", MUTED)]:
            fig.text(x, ypos, text, va="center", ha="right", family=MONO, size=11, color=ink, weight=style)
    fig.text(0.055, 0.042, "Verified traces include deaths, timeouts and wins.", color=MUTED, size=9.5)
    note = f"{stopped} interrupted attempts counted as errors" if stopped else "Each milestone counts once per run"
    fig.text(0.945, 0.042, note, color=MUTED, ha="right", size=9.5)
    save(fig, path)


def timelines(report, path):
    batch, totals = report["baseline"], report["totals"]
    stages = totals.get("milestones", {})
    if batch["objective"] not in stages:
        return
    colors = {
        "log": "#9eccc2", "stone_pickaxe": "#4aac98", "iron_pickaxe": "#08796c",
        "diamond_pickaxe": "#295d82", "ten_obsidian": "#584986", "nether": "#db652b",
        "blaze_rod": "#f4a344", "ender_pearl": "#abac43", "ender_eye": "#709257",
        "return_overworld": "#366046", "end": "#a363a2", "dragon_kill": "#74315f",
        "game_completion": "#152e31",
    }
    keys = [key for key in colors if key in stages]
    goal = batch["objective"]
    if goal not in keys:
        keys.append(goal)
        colors[goal] = BLUE
    limit = batch["settings"]["ticks"] / 1200
    n = totals["scheduled"]
    fig = Figure(figsize=(14, 9.5), facecolor=PAPER)
    heading(fig, report, "Progress in each world")
    metrics(fig, [
        ("Random worlds", f"{n:,}", INK),
        ("Time limit", f"{limit:g} min", INK),
        (STAGE_LABELS[goal], f'{stages[goal]["successes"]} / {n}', TEAL),
        ("Survived", f'{totals["survivalRate"]:.1%}', BLUE),
    ])
    ax = axes(fig, [0.055, 0.117, 0.536, 0.46], "x")
    ax.set_xlim(0, limit)
    ax.set_ylim(-0.65, n - 0.35)
    ax.set_yticks([])
    ax.xaxis.set_major_locator(MaxNLocator(7))
    ax.xaxis.set_major_formatter("{x:g} min")
    fig.text(0.055, 0.61, "Furthest milestone reached over time", color=INK, fontsize=12.5, weight="bold")
    fig.text(0.637, 0.61, "Milestone", color=INK, fontsize=12.5, weight="bold")
    fig.text(0.858, 0.61, "Worlds", ha="right", color=MUTED, fontsize=10)
    fig.text(0.945, 0.61, "Median", ha="right", color=MUTED, fontsize=10)
    palette = ["#d5e0df", *(colors[key] for key in keys)]
    segments, fills = [], []
    markers = {"died": ("x", RED), "won": ("D", INK), "error": ("s", MUTED)}

    def rank(trial):
        reached = trial.get("firstTick", {})
        furthest = max((i for i, key in enumerate(keys, 1) if key in reached), default=0)
        return furthest, trial.get("ticks", 0)

    for row, trial in enumerate(sorted(batch["episodes"], key=rank)):
        reached = trial.get("firstTick", {})
        end = trial.get("ticks", 0) / 1200
        events = sorted((reached[key] / 1200, i) for i, key in enumerate(keys, 1) if key in reached)
        previous, current = 0, 0
        for when, stage in [*events, (end, len(palette))]:
            if stage <= current:
                continue
            if when > previous:
                segments.append([(previous, row), (when, row)])
                fills.append(palette[current])
            previous, current = when, stage
        if trial["status"] in markers:
            marker, color = markers[trial["status"]]
            ax.scatter(end, row, marker=marker, s=20 if marker == "D" else 10,
                       color=color, linewidths=0.9, zorder=4, clip_on=False)
    ax.add_collection(LineCollection(segments, colors=fills, linewidths=min(9, 272 / n), capstyle="butt"))
    for index, key in enumerate(keys):
        y = 0.55 - index * min(0.065, 0.415 / max(1, len(keys) - 1))
        result = stages[key]
        median = "—" if result["medianTick"] is None else f'{result["medianTick"] / 1200:.1f} min'
        fig.text(0.637, y, "■", color=colors[key], va="center", fontsize=13)
        fig.text(0.658, y, STAGE_LABELS[key], color=INK, va="center", fontsize=10)
        fig.text(0.858, y, str(result["successes"]), ha="right", va="center", color=INK, fontfamily=MONO)
        fig.text(0.945, y, median, ha="right", va="center", color=MUTED, fontfamily=MONO)
    fig.text(0.055, 0.038, "Gray · Before first milestone      ×  Death      ◆  Credits      ■  Run error",
             color=MUTED, fontsize=9.5)
    fig.text(0.945, 0.038, "Simulated minutes at 20 TPS    ·    Medians among worlds that reached each stage",
             color=MUTED, fontsize=9.5, ha="right")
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
    nether_entry(reports, directory / "nether.png")
    reach(latest, directory / "reach.png")
    timelines(latest, directory / "timelines.png")
    performance(latest, directory / "performance.png")
    paths(latest, releases / latest["version"] / "tracks.csv", directory / "paths.png")


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO, format="%(message)s")
    render(Path(__file__).resolve().parent)
