import argparse
import csv
import gzip
import hashlib
import json
import logging
import math
import re
import shutil
import statistics
import tempfile
import zipfile
from collections import Counter
from concurrent.futures import ProcessPoolExecutor
from contextlib import ExitStack
from datetime import datetime, timedelta
from pathlib import Path

import orjson


ROOT = Path(__file__).resolve().parents[1]
SETTINGS = ("ticks", "mode", "fov", "width", "height")
DEFAULT_WORLDS = 100
LOG = logging.getLogger("heurimc")
STAGES = (
    "log", "three_logs", "planks", "crafting_table", "wooden_pickaxe", "cobblestone", "stone_pickaxe",
    "raw_iron", "furnace", "iron_ingot", "iron_pickaxe",
    "bucket", "diamond", "diamond_pickaxe", "flint_and_steel", "water_bucket",
    "obsidian", "ten_obsidian", "nether",
    "golden_boots", "blaze_rod", "ender_pearl", "ender_eye",
    "return_overworld", "end", "dragon_kill", "game_completion",
)


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def frames(folder):
    zipped = folder / "trace.jsonl.gz"
    stream = gzip.open(zipped, "rb") if zipped.exists() else (folder / "trace.jsonl").open("rb")
    with stream as trace:
        for tick, line in enumerate(trace):
            frame = orjson.loads(line)
            if frame["observation"]["tick"] != tick:
                raise ValueError(f"Nonconsecutive observations in {folder}")
            yield frame


def interrupted_batch(folder, batch):
    if (folder / "finished.json").exists():
        raise ValueError(f"Batch is already finalized in {folder}")
    started = set()
    failed = []
    last_write = 0
    for number in range(1, batch["episodes"] + 1):
        episode = folder / str(number)
        artifacts = [episode / name for name in ("trace.jsonl.gz", "trace.jsonl", "summary.json", "timing.json")]
        writes = [file.stat().st_mtime for file in artifacts if file.is_file()]
        if not writes:
            continue
        started.add(number)
        last_write = max(last_write, *writes)
        if not (episode / "timing.json").is_file():
            failed.append(number)
    if not started:
        raise ValueError(f"No started episodes in {folder}")
    # The last persisted observation is a lower bound on elapsed time after a host interruption.
    seconds = last_write - datetime.fromisoformat(batch["startedAt"]).timestamp()
    return started, {"wallSeconds": round(seconds, 6), "failed": failed}


def load_batch(folder, vision, *, interrupted=False):
    batch = read(folder / "batch.json")
    numbers = range(1, batch["episodes"] + 1)
    recovery = {}
    if interrupted:
        started, result = interrupted_batch(folder, batch)
        recovery = {"interruption": {
            "planned": batch["episodes"], "unstarted": sorted(set(numbers) - started),
            "interrupted": result["failed"], "wallTimeSource": "lastArtifactWrite",
        }}
        numbers = sorted(started)
    else:
        result = read(folder / "finished.json")
    if batch["version"] != vision["version"]:
        raise ValueError(f"Version mismatch in {folder}")
    failed = set(result["failed"])
    if (batch["episodes"] < 1 or batch["workers"] < 1 or result["wallSeconds"] <= 0
            or len(failed) != len(result["failed"]) or not failed.issubset(range(1, batch["episodes"] + 1))):
        raise ValueError(f"Invalid batch outcome in {folder}")
    settings = {key: batch[key] for key in SETTINGS}
    objective = batch.get("objective", "survival")
    trials = []
    for number in numbers:
        episode = folder / str(number)
        if number in failed:
            trials.append({"number": number, "status": "error",
                           **({"reason": "batch_interrupted"} if interrupted else {})})
            continue
        summary = read(episode / "summary.json")
        timing = read(episode / "timing.json")
        ticks = summary["ticks"]
        transitions = summary.get("transitions", [])
        previous_tick = 0
        for change in transitions:
            if not previous_tick < change["tick"] <= ticks or change["playerTicks"] not in (1, 2):
                raise ValueError(f"Invalid dimension timing in {episode}")
            previous_tick = change["tick"]
        player_ticks = ticks + sum(change["playerTicks"] - 1 for change in transitions)
        if (summary["version"] != batch["version"] or summary["minecraft"] != vision["minecraft"]
                or summary["settings"] != settings or player_ticks != summary["playerTicks"]
                or not 0 < ticks <= settings["ticks"] or summary["status"] not in ("tick_limit", "died", "won")
                or bool(summary.get("credits")) != (summary["status"] == "won")
                or not 0 <= summary.get("dragonKillTick", 0) <= ticks
                or (summary["status"] == "won" and (objective != "game_completion"
                    or not 0 < summary.get("dragonKillTick", 0) < ticks
                    or summary["last"]["dimension"] != "minecraft:the_end"))
                or (summary["status"] == "tick_limit" and ticks != settings["ticks"])):
            raise ValueError(f"Invalid episode outcome in {episode}")
        trials.append({
            "number": number,
            "policy": summary["policy"],
            "status": summary["status"],
            "finalHealth": 0 if summary["status"] == "died" else summary["last"]["health"],
            "ticks": ticks,
            **({"transitions": transitions, "playerTicks": player_ticks} if transitions else {}),
            "loopSeconds": summary["seconds"],
            "wallSeconds": timing["wallSeconds"],
            "tps": round(summary["tps"], 3),
            "horizontalDistance": round(summary["horizontalDistance"], 3),
            **({"dragonKillTick": summary["dragonKillTick"]} if summary.get("dragonKillTick") else {}),
            **({"credits": True} if summary.get("credits") else {}),
        })
    if objective not in (*STAGES, "survival", "game_completion"):
        raise ValueError(f"Unknown benchmark objective {objective}")
    return {
        "id": folder.name,
        **recovery,
        **({"revision": batch["revision"]} if batch.get("revision") else {}),
        "startedAt": batch["startedAt"],
        "snapshot": batch["snapshot"],
        "objective": objective,
        "settings": settings,
        "workers": batch["workers"],
        "wallSeconds": result["wallSeconds"],
        "episodes": trials,
    }


def combine_batches(batches):
    first = batches[0]
    if any(batch["snapshot"] is not None or batch["settings"]["mode"] != "sprint" for batch in batches):
        raise ValueError("The baseline requires fresh random worlds in sprint mode")
    if len(batches) == 1:
        return first
    if not re.fullmatch(r"[0-9a-f]{40}", first.get("revision", "")):
        raise ValueError("Combining batches requires a fixed Git revision")
    for key in ("revision", "settings", "objective"):
        if any(batch.get(key) != first[key] for batch in batches):
            raise ValueError(f"Inconsistent {key} across batches")
    sources = []
    episodes = []
    events = []
    for batch in sorted(batches, key=lambda b: datetime.fromisoformat(b["startedAt"])):
        start = datetime.fromisoformat(batch["startedAt"])
        end = start + timedelta(seconds=batch["wallSeconds"])
        events.extend(((start, batch["workers"]), (end, -batch["workers"])))
        sources.append({
            "id": batch["id"], "startedAt": batch["startedAt"], "workers": batch["workers"],
            "wallSeconds": batch["wallSeconds"], "episodes": len(batch["episodes"]),
            **({"interruption": batch["interruption"]} if "interruption" in batch else {}),
        })
        for trial in batch["episodes"]:
            episodes.append({
                **trial, "number": len(episodes) + 1,
                "batchId": batch["id"], "sourceEpisode": trial["number"],
            })
    # End events precede starts at a shared boundary. Idle gaps are excluded.
    active = peak = 0
    elapsed = timedelta()
    previous = None
    for time, change in sorted(events):
        if active:
            elapsed += time - previous
        active += change
        peak = max(peak, active)
        previous = time
    return {
        **{key: value for key, value in first.items() if key != "interruption"},
        "id": sources[0]["id"], "startedAt": sources[0]["startedAt"], "sources": sources,
        "episodes": episodes, "workers": peak, "wallSeconds": elapsed.total_seconds(),
    }


def interval(successes, scheduled):
    rate = successes / scheduled
    z = statistics.NormalDist().inv_cdf(0.975)
    scale = z ** 2 / scheduled
    radius = math.sqrt(scale * (rate * (1 - rate) + scale / 4))
    center = rate + scale / 2
    return [round((center + delta) / (1 + scale), 6) for delta in (-radius, radius)]


def milestones(state, reached):
    logs = 0
    obsidian = 0
    if state["dimension"] == "minecraft:the_nether":
        reached.setdefault("nether", state["tick"])
    elif state["dimension"] == "minecraft:overworld" and "nether" in reached:
        reached.setdefault("return_overworld", state["tick"])
    elif state["dimension"] == "minecraft:the_end":
        reached.setdefault("end", state["tick"])
    for stack in state["inventory"]:
        item = stack["item"].removeprefix("minecraft:")
        if item == "obsidian":
            obsidian += stack["count"]
        if item.endswith("_log"):
            logs += stack["count"]
        if item.endswith("_planks"):
            reached.setdefault("planks", state["tick"])
        if item in ("cobbled_deepslate", "blackstone"):
            reached.setdefault("cobblestone", state["tick"])
        if item in STAGES:
            reached.setdefault(item, state["tick"])
    if obsidian >= 10:
        reached.setdefault("ten_obsidian", state["tick"])
    if logs:
        reached.setdefault("log", state["tick"])
    if logs >= 3:
        reached.setdefault("three_logs", state["tick"])


def stage_totals(batch):
    trials = batch["episodes"]
    result = {}
    goals = STAGES[:max(2, STAGES.index(batch["objective"]) + 1)] if batch["objective"] in STAGES else STAGES
    for stage in goals:
        times = [trial["firstTick"][stage] for trial in trials if stage in trial.get("firstTick", {})]
        result[stage] = {
            "successes": len(times),
            "rate": round(len(times) / len(trials), 6),
            "wilson95": interval(len(times), len(trials)),
            "medianTick": statistics.median(times) if times else None,
            "fastestTick": min(times, default=None),
        }
    return result


def totals(batch):
    trials = batch["episodes"]
    completed = [trial for trial in trials if trial["status"] != "error"]
    survivors = sum(trial["status"] != "died" for trial in completed)
    full_games = trials if batch["objective"] == "game_completion" else []
    wins = sum(trial["status"] == "won" for trial in full_games)
    ticks = sum(trial["ticks"] for trial in completed)
    seconds = sum(trial["loopSeconds"] for trial in completed)
    rate = survivors / len(trials)
    return {
        "scheduled": len(trials),
        "survived": survivors,
        "deaths": len(completed) - survivors,
        "errors": len(trials) - len(completed),
        "survivalRate": round(rate, 6),
        "survivalWilson95": interval(survivors, len(trials)),
        "gameCompletion": {
            "attempts": len(full_games),
            "wins": wins,
            "rate": round(wins / len(full_games), 6) if full_games else None,
            **({"wilson95": interval(wins, len(full_games))} if full_games else {}),
        },
        "simulatedTicks": ticks,
        "simulatedSeconds": ticks / 20,
        "loopSeconds": round(seconds, 3),
        "loopTps": round(ticks / seconds, 3) if seconds else None,
        "loopSpeedup": round(ticks / seconds / 20, 3) if seconds else None,
        "batchSpeedup": round(ticks / batch["wallSeconds"] / 20, 3),
    }


def record_episode(job):
    episode, trial, objective, hash_trace, destination = job
    if hash_trace:
        trace = episode / "trace.jsonl.gz"
        with (trace if trace.exists() else episode / "trace.jsonl").open("rb") as stream:
            trial["traceSha256"] = hashlib.file_digest(stream, "sha256").hexdigest()
    with destination.open("w", encoding="utf-8", newline="") as output:
        writer = csv.writer(output, lineterminator="\n")
        count = 0
        visible_faces = 0
        entity_ticks = 0
        minimum_health = trial["finalHealth"]
        reached = {}
        previous = None
        expected = {change["tick"]: change for change in trial.get("transitions", [])}
        for frame in frames(episode):
            state = frame["observation"]
            if (previous is None or previous["dimension"] != state["dimension"]
                    or previous["inventory"] != state["inventory"]):
                milestones(state, reached)
            if previous is None:
                if state["inventory"] or state["dimension"] != "minecraft:overworld":
                    raise ValueError(f"Expected an empty inventory in the Overworld in {episode}")
                start_x, start_z = state["x"], state["z"]
            elif previous["dimension"] != state["dimension"]:
                change = expected.pop(count, None)
                if not change or change["from"] != previous["dimension"] or change["to"] != state["dimension"]:
                    raise ValueError(f"Unverified dimension change at tick {count} in {episode}")
                start_x += state["x"] - previous["x"]
                start_z += state["z"] - previous["z"]
            previous = state
            if count + 1 == trial.get("dragonKillTick"):
                if state["dimension"] != "minecraft:the_end":
                    raise ValueError(f"Invalid dragon kill in {episode}")
                reached["dragon_kill"] = count + 1
            if count % 10 == 0 or count == trial["ticks"] - 1:
                writer.writerow((trial["number"], count, round(state["x"] - start_x, 3),
                                 round(state["z"] - start_z, 3)))
            visible_faces += len(state["view"]["blocks"])
            entity_ticks += bool(state["view"]["entities"])
            minimum_health = min(minimum_health, state["health"])
            count += 1
        if count in expected:
            last = read(episode / "summary.json")["last"]
            change = expected.pop(count)
            if not last or change["from"] != previous["dimension"] or change["to"] != last["dimension"]:
                raise ValueError(f"Unverified final dimension change in {episode}")
        if expected or count != trial["ticks"]:
            raise ValueError(f"Incomplete trace in {episode}")
        if objective != "survival":
            last = read(episode / "summary.json")["last"]
            if last:
                milestones(last, reached)
            if trial["status"] == "won":
                if "dragon_kill" not in reached or previous["dimension"] != "minecraft:the_end":
                    raise ValueError(f"Incomplete victory in {episode}")
                reached["game_completion"] = count
            trial["firstTick"] = reached
        trial["meanVisibleFaces"] = round(visible_faces / count, 2)
        trial["ticksWithVisibleEntities"] = entity_ticks
        trial["minimumHealth"] = minimum_health
    return trial


def record_tracks(folders, batch, destination):
    with tempfile.TemporaryDirectory(dir=destination.parent) as temp:
        jobs = []
        for trial in batch["episodes"]:
            if trial["status"] == "error":
                continue
            folder = folders[trial.get("batchId", batch["id"])]
            episode = folder / str(trial.get("sourceEpisode", trial["number"]))
            part = Path(temp) / f"{trial['number']}.csv"
            jobs.append((episode, trial, batch["objective"], "sources" in batch, part))
        workers = min(batch["workers"], len(jobs), 4)
        with ExitStack() as scope, destination.open("wb") as output:
            output.write(b"episode,tick,dx,dz\n")
            if workers > 1:
                executor = scope.enter_context(ProcessPoolExecutor(max_workers=workers))
                results = executor.map(record_episode, jobs)
            else:
                results = map(record_episode, jobs)
            trace_hashes = set()
            for index, (job, result) in enumerate(zip(jobs, results, strict=True), start=1):
                episode, trial, _, hash_trace, part = job
                if hash_trace:
                    digest = result["traceSha256"]
                    if digest in trace_hashes:
                        raise ValueError(f"Duplicate trajectory in {episode}")
                    trace_hashes.add(digest)
                trial.update(result)
                with part.open("rb") as track:
                    shutil.copyfileobj(track, output)
                if index % 10 == 0 or index == len(jobs):
                    LOG.info("Verified %d/%d complete traces", index, len(jobs))


def visible_counts(view):
    counts = Counter(face["block"] for face in view["blocks"])
    counts.update(entity["type"] for entity in view["entities"])
    return counts


def replay_pair(realtime, sprint, source, vision):
    normal = load_batch(realtime, vision)
    fast = load_batch(sprint, vision)
    snapshot = normal["snapshot"]
    if (not snapshot or snapshot != fast["snapshot"] or not snapshot.startswith(source.name + "/")
            or not snapshot.split("/", 1)[-1].isdecimal()
            or len(normal["episodes"]) != 1 or len(fast["episodes"]) != 1
            or normal["settings"]["mode"] != "realtime"
            or fast["settings"] != normal["settings"] | {"mode": "sprint"}):
        raise ValueError("Each timing pair needs two single runs from the same snapshot and camera")
    result = {"realtime": normal, "sprint": fast}
    if any(batch["episodes"][0]["status"] == "error" for batch in (normal, fast)):
        return result
    saved = read(source / snapshot.split("/")[1] / "summary.json")["last"]
    matches = {"player": 0, "controls": 0, "view": 0}
    count = 0
    restored = []
    first_difference = None
    last_difference = None
    excess = {"realtime": Counter(), "sprint": Counter()}
    for left, right in zip(frames(realtime / "1"), frames(sprint / "1")):
        a, b = left["observation"], right["observation"]
        if count == 0:
            restored = [all(math.isclose(state[key], saved[key], abs_tol=1e-6) for key in ("x", "y", "z"))
                        for state in (a, b)]
        if left != right:
            if first_difference is None:
                first_difference = count
            last_difference = count
            normal_counts, fast_counts = visible_counts(a["view"]), visible_counts(b["view"])
            excess["realtime"].update(normal_counts - fast_counts)
            excess["sprint"].update(fast_counts - normal_counts)
        matches["controls"] += left["controls"] == right["controls"]
        matches["view"] += a.pop("view") == b.pop("view")
        matches["player"] += a == b
        count += 1
    if count != min(batch["episodes"][0]["ticks"] for batch in (normal, fast)):
        raise ValueError(f"Incomplete paired traces for {snapshot}")
    result["comparison"] = {
        "savedPositionRestored": all(restored),
        "comparedFrames": count,
        "matchingFrames": matches,
        "firstDifferentFrame": first_difference,
        "lastDifferentFrame": last_difference,
        "extraVisibleFacesAndEntities": excess,
    }
    return result


def required_worlds(version):
    return 200 if version == "2.0.0" else DEFAULT_WORLDS


def record(batch_path, output, pair_paths=(), parallel_path=None, additional_batches=(), interrupted_batches=()):
    from charts import render

    vision = read(ROOT / "simulation/build/reports/vision.json")
    version = vision["version"]
    if not re.fullmatch(r"\d+\.\d+\.\d+", version) or not vision["checks"]:
        raise ValueError("A verified three-part release version is required")
    paths = [path.resolve() for path in (batch_path, *additional_batches, *interrupted_batches)]
    folders = {path.name: path for path in paths}
    interrupted = {path.resolve() for path in interrupted_batches}
    fresh = [load_batch(path, vision, interrupted=path in interrupted) for path in paths]
    baseline = combine_batches(fresh)
    pairs = [replay_pair(normal, fast, batch_path, vision) for normal, fast in pair_paths]
    parallel = load_batch(parallel_path, vision) if parallel_path else None
    if parallel and (parallel["workers"] < 2 or len(parallel["episodes"]) < 2):
        raise ValueError("Parallel validation requires at least two workers and episodes")
    if parallel:
        parallel["workerSeconds"] = sum(trial.get("wallSeconds", 0) for trial in parallel["episodes"])
        for trial in parallel["episodes"]:
            if trial["status"] != "error":
                first = next(frames(parallel_path / str(trial["number"])))["observation"]["view"]
                trial["initialVerticalFov"] = first["verticalFov"]
                trial["initialHorizontalFov"] = first["horizontalFov"]
    batches = fresh + [pair[mode] for pair in pairs for mode in ("realtime", "sprint")]
    if parallel:
        batches.append(parallel)
    if (len({batch["id"] for batch in batches}) != len(batches)
            or len({batch["startedAt"] for batch in fresh}) != len(fresh)):
        raise ValueError("Each batch can only be counted once")
    policies = {trial["policy"] for batch in batches for trial in batch["episodes"] if "policy" in trial}
    if len(policies) > 1:
        raise ValueError("A release evaluation must use a single policy")
    client = {}
    if baseline["objective"] != "survival":
        artifact = ROOT / "client" / "build" / "libs" / f"heurimc-{version}.jar"
        with zipfile.ZipFile(artifact) as jar:
            mod = json.loads(jar.read("fabric.mod.json"))
            if (mod["version"] != version or mod["environment"] != "client"
                    or mod["depends"]["minecraft"] != vision["minecraft"]
                    or "dev/heurimc/core/SurvivalPolicy.class" not in jar.namelist()
                    or any("simulation/" in name or "carpet/" in name for name in jar.namelist())):
                raise ValueError(f"Invalid standalone client artifact {artifact}")
        client = {"client": {"file": artifact.name, "sha256": hashlib.sha256(artifact.read_bytes()).hexdigest()}}
    report = {
        "version": version,
        **client,
        "minecraft": vision["minecraft"],
        "policy": next(iter(policies), None),
        "visionChecks": vision["checks"],
        "totals": totals(baseline),
        "baseline": baseline,
        "timingPairs": pairs,
        "parallel": parallel,
    }
    if output.resolve() == ROOT / "benchmarks" and tuple(map(int, version.split("."))) >= (0, 7, 0):
        if len(baseline["episodes"]) < required_worlds(version) or not baseline.get("revision"):
            raise ValueError(f"Release {version} requires at least {required_worlds(version)} worlds at a fixed revision")
        games = report["totals"]["gameCompletion"]
        if version == "1.0.0" and not games["wins"]:
            raise ValueError("Version 1.0.0 requires a verified game completion")
        if version == "2.0.0" and (not games["attempts"] or games["wins"] * 10 < games["attempts"] * 9):
            raise ValueError("Version 2.0.0 requires at least 90% game completion")
    releases = output / "releases"
    releases.mkdir(exist_ok=True, parents=True)
    destination = releases / version
    with tempfile.TemporaryDirectory(dir=output) as temp:
        stage = Path(temp)
        record_tracks(folders, baseline, stage / "tracks.csv")
        if baseline["objective"] != "survival":
            report["totals"]["milestones"] = stage_totals(baseline)
        summary = json.dumps(report, indent=2, allow_nan=False) + "\n"
        (stage / "summary.json").write_text(summary, encoding="utf-8", newline="\n")
        if destination.exists():
            same_tracks = (destination / "tracks.csv").read_bytes() == (stage / "tracks.csv").read_bytes()
            if read(destination / "summary.json") != report or not same_tracks:
                raise FileExistsError(f"Results already recorded for {version}. Use --output for a separate evaluation.")
        else:
            stage.rename(destination)
    LOG.info("Recorded %s in %s", version, destination)
    render(output)


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO, format="%(message)s")
    parser = argparse.ArgumentParser(description="Archive a verified release and redraw the benchmark figures.")
    parser.add_argument("batch", type=Path, help="A completed random-world sprint batch in runs/")
    parser.add_argument("--additional-batch", type=Path, action="append", default=[],
                        help="Another fresh batch with the same revision, objective and settings (repeatable)")
    parser.add_argument("--interrupted-batch", type=Path, action="append", default=[],
                        help="A stopped batch without finished.json. Count unfinished attempts as errors (repeatable)")
    parser.add_argument("--pair", type=Path, nargs=2, action="append", default=[], metavar=("REALTIME", "SPRINT"))
    parser.add_argument("--parallel", type=Path, help="An independent multi-worker validation batch")
    parser.add_argument("--output", type=Path, default=ROOT / "benchmarks")
    args = parser.parse_args()
    record(args.batch, args.output, args.pair, args.parallel, args.additional_batch, args.interrupted_batch)
