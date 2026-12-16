"""Summarize only complete runs. Durations in read/frames records are nanoseconds."""
import argparse
import json
import math
from pathlib import Path

def stats(values):
    ordered = sorted(values)
    return {f"p{n}_ms": round(ordered[math.ceil(len(values) * n / 100) - 1], 2) for n in (50, 95, 100)}

def report(path):
    rows = [line.split() for line in Path(path).read_text().splitlines() if line.strip()]
    rows = iter(rows)

    def take(kind, size, label=None):
        row = next(rows, [])
        if len(row) != size or row[0] != kind or (label and row[1] != label):
            raise ValueError(f"Expected {kind} {label or ''}, got {row}")
        return row

    reads = {"cold": [], "suite": []}
    launches = []
    anchors = set()
    phases = {}
    displays = set()
    for task in ["cold"] * 10 + ["suite"]:
        launch = int(take("launch", 3, task)[2])
        if launch <= 0:
            raise ValueError("Missing launch timing")
        if task == "cold":
            launches.append(launch)
        _, _, size, rate = take("start", 4, task)
        hz = float(rate)
        displays.add((size, hz))
        if len(displays) != 1 or not math.isfinite(hz) or hz <= 0:
            raise ValueError("Unstable display configuration")
        for index in range(1, 2 if task == "cold" else 31):
            row = take("read", 7, str(index))
            draw, commit, chapter, page, offset = map(int, row[2:])
            if not 0 < draw <= commit or min(chapter, page, offset) < 0:
                raise ValueError("Invalid first-frame sample")
            reads[task].append(commit / 1e6)
            anchors.add((chapter, page, offset))
        if task == "suite":
            for name in ("menu", "middle", "corner"):
                r = take("frames", 9, name)
                total, slow, late, lost, p95, peak = map(int, r[3:])
                if (float(r[2]) != hz or total <= 0 or lost != 0 or not 0 < p95 <= peak
                        or not 0 <= slow <= total or not 0 <= late <= total):
                    raise ValueError(f"Invalid or missing frame metrics for {name}")
                phases[name] = dict(hz=hz, frames=total, over_period=slow,
                    over_percent=round(100 * slow / total, 3), missed_deadlines=late,
                    missing_metrics=lost, p95_ms=round(p95 / 1e6, 2), max_ms=round(peak / 1e6, 2))
        take("done", 2, task)
    if len(anchors) != 1 or next(rows, None) is not None:
        raise ValueError("Inconsistent reading position or unexpected extra samples")
    return dict(display=size, warm_within_budget=sorted(reads["suite"])[28] <= 500,
                launch=stats(launches), cold_read=stats(reads["cold"]),
                warm_read=stats(reads["suite"]), anchor=next(iter(anchors)), phases=phases)

def compare(base, candidate):
    for key in ("display", "anchor"):
        if base[key] != candidate[key]:
            raise ValueError(f"Changed {key}")
    reference = base["phases"]["middle"]
    checks = {"warm_p95_at_most_500ms": candidate["warm_within_budget"]}
    for name in ("middle", "corner"):
        phase = candidate["phases"][name]
        if reference["hz"] != phase["hz"]:
            raise ValueError("Changed refresh rate")
        checks[name + "_below_5_percent"] = phase["over_period"] * 20 < phase["frames"]
        checks[name + "_within_baseline"] = (
            phase["over_period"] * reference["frames"] <= reference["over_period"] * phase["frames"]
        )
    return checks


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("baseline")
    parser.add_argument("candidate", nargs="?")
    args = parser.parse_args()
    result = {"baseline": report(args.baseline)}
    if args.candidate:
        result["candidate"] = report(args.candidate)
        result["checks"] = compare(result["baseline"], result["candidate"])
    print(json.dumps(result, ensure_ascii=False, indent=2))
    if "checks" in result and not all(result["checks"].values()):
        raise SystemExit(1)
