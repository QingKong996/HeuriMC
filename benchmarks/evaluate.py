import argparse
import logging
import os
import shutil
import subprocess
from pathlib import Path

from record import ROOT, load_batch, read, record, required_worlds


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
            if "HeuriMC tick_limit:" in line or "HeuriMC died:" in line or "HeuriMC won:" in line:
                LOG.info("%s", line.strip())
    if not folder or not (folder / "finished.json").is_file():
        raise RuntimeError(f"Simulation stopped before the batch finished (exit {task.returncode})")
    return folder


def evaluate(episodes, ticks, workers, output, replay):
    subprocess.run([GRADLE, "build", "--console=plain"], cwd=ROOT, check=True)
    vision = read(ROOT / "simulation/build/reports/vision.json")
    minimum = required_worlds(vision["version"])
    if episodes is None:
        episodes = minimum
    if output and (output / "releases" / vision["version"]).exists():
        raise FileExistsError("This version is already archived. Omit --output for a local evaluation.")
    source = ""
    if shutil.which("git") and (ROOT / ".git").exists():
        changes = subprocess.check_output(["git", "status", "--porcelain"], cwd=ROOT)
        if not changes:
            source = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    if output and output.resolve() == ROOT / "benchmarks" and (episodes < minimum or not source):
        raise ValueError(f"Release evaluations require at least {minimum} worlds and a clean Git revision")
    fresh = simulate(episodes=episodes, workers=workers, ticks=ticks, mode="sprint", revision=source)
    if not replay:
        record(fresh, output or fresh / "report")
        return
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
    parser.add_argument("--episodes", type=int, help="Fresh worlds (default 100, or 200 for 2.0.0)")
    parser.add_argument("--ticks", type=int, default=1200)
    parser.add_argument("--workers", type=int, default=1)
    parser.add_argument("--skip-replay", action="store_true")
    parser.add_argument("--output", type=Path, help="Release archive directory (default runs/<batch>/report)")
    args = parser.parse_args()
    if (args.episodes is not None and args.episodes < 1) or min(args.workers, args.ticks) < 1:
        parser.error("--episodes, --workers and --ticks must be positive")
    evaluate(args.episodes, args.ticks, args.workers, args.output, not args.skip_replay)
