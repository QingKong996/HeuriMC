import argparse
import logging
import os
import subprocess
from pathlib import Path

from record import ROOT, load_batch, read, record


GRADLE = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
LOG = logging.getLogger("heurimc")


def simulate(**settings):
    command = [GRADLE, "simulate", "--console=plain"]
    command.extend(f"-P{key}={value}" for key, value in settings.items())
    folder = None
    with subprocess.Popen(command, cwd=ROOT, stdout=subprocess.PIPE, encoding="utf-8", errors="replace") as task:
        for line in task.stdout:
            if line.startswith("HeuriMC results: "):
                folder = ROOT / "runs" / Path(line.removeprefix("HeuriMC results: ").strip()).name
                LOG.info("Running %s with %s", folder.name, settings)
            if "HeuriMC tick_limit:" in line or "HeuriMC died:" in line:
                LOG.info("%s", line.strip())
    if not folder or not (folder / "finished.json").is_file():
        raise RuntimeError(f"Simulation stopped before the batch finished (exit {task.returncode})")
    return folder


def evaluate(episodes, output):
    subprocess.run([GRADLE, "build", "--console=plain"], cwd=ROOT, check=True)
    vision = read(ROOT / "simulation/build/reports/vision.json")
    if output and (output / "releases" / vision["version"]).exists():
        raise FileExistsError("This version is already archived. Omit --output for a local evaluation.")
    fresh = simulate(episodes=episodes, workers=1, ticks=1200, mode="sprint")
    baseline = load_batch(fresh, vision)
    survivors = [(fresh / str(trial["number"])).relative_to(ROOT).as_posix()
                 for trial in baseline["episodes"] if trial["status"] == "tick_limit"]
    pairs = []
    for index, snapshot in enumerate(survivors[:3]):
        order = ("realtime", "sprint") if index % 2 == 0 else ("sprint", "realtime")
        runs = {mode: simulate(snapshot=snapshot, mode=mode, ticks=600) for mode in order}
        pairs.append((runs["realtime"], runs["sprint"]))
    parallel = None
    if survivors:
        parallel = simulate(snapshot=survivors[0], episodes=2, workers=2, ticks=240, fov=90, width=1280, height=960)
    record(fresh, output or fresh / "report", pairs, parallel)


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO, format="%(message)s")
    parser = argparse.ArgumentParser(description="Run the HeuriMC survival, replay and concurrency benchmarks.")
    parser.add_argument("--episodes", type=int, default=24, help="Number of fresh worlds (default 24)")
    parser.add_argument("--output", type=Path, help="Release archive directory (default runs/<batch>/report)")
    args = parser.parse_args()
    if args.episodes < 1:
        parser.error("--episodes must be positive")
    evaluate(args.episodes, args.output)
