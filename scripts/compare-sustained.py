"""Compare two eligible SurfaceFlinger samples in one uninterrupted game session."""
import argparse
import json
import runpy
from datetime import datetime
from pathlib import Path

tools = runpy.run_path(str(Path(__file__).with_name("summarize-timestats.py")))


def load(folder):
    meta = json.loads((folder / "capture.json").read_text(encoding="utf-8-sig"))
    if meta["comparable"] is not True or not meta["statsLayer"]:
        raise ValueError(f"Unusable capture: {folder}")
    start = datetime.fromisoformat(meta["startUtc"].replace("Z", "+00:00"))
    stop = datetime.fromisoformat(meta["endUtc"].replace("Z", "+00:00"))
    seconds = (stop - start).total_seconds()
    if seconds < 59:
        raise ValueError("Collect at least 60 seconds per sample")
    data = (folder / "timestats.txt").read_bytes()
    hist = tools["game_histogram"](data.decode("utf-16" if data.startswith((b"\xff\xfe", b"\xfe\xff")) else "utf-8-sig"), meta["statsLayer"])
    count = sum(hist.values())
    duration = sum(ms * n for ms, n in hist.items())
    if not 0.9 <= duration / (1000 * seconds) <= 1.1:
        raise ValueError("Histogram time coverage outside 90–110%")
    identity = tuple(meta["before"].get(k) for k in ("session", "revision", "path", "buffer", "inputMode"))
    if not all(identity) or identity != tuple(meta["after"].get(k) for k in ("session", "revision", "path", "buffer", "inputMode")):
        raise ValueError("Capture changed session, revision or renderer")
    return identity, start, {
        "estimated_fps": count * 1000 / duration,
        "low_1pct": tools["slowest_one_percent_fps"](hist, count),
        "p95_ms": tools["percentile"](hist, count, .95),
        "over_50_ms": sum(n for ms, n in hist.items() if ms > 50)
    }


def compare(first, last):
    a, t0, early = load(first)
    b, t1, late = load(last)
    if a != b or (t1 - t0).total_seconds() < 1800:
        raise ValueError("Require matching sessions with starts at least 30 minutes apart")
    loss = 100 * (1 - late["estimated_fps"] / early["estimated_fps"])
    return {"first": early, "last": late, "fps_loss_percent": loss,
            "sample_targets_met": loss < 10 and all(
                s["estimated_fps"] >= 58 and s["low_1pct"] >= 45 and s["p95_ms"] <= 20
                for s in (early, late))}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("first", type=Path)
    parser.add_argument("last", type=Path)
    args = parser.parse_args()
    print(json.dumps(compare(args.first, args.last), indent=2))
