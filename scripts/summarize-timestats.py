"""Summarize the present-to-present histogram for one exact SurfaceFlinger layer."""
import argparse
from collections import Counter
import math
from pathlib import Path
import re


def game_histogram(dump, layer):
    histogram = Counter()
    for section in re.split(r"(?m)^\s*layerName\s*=\s*", dump)[1:]:
        name, _, fields = section.partition("\n")
        if name.strip() != layer:
            continue
        buckets = re.search(r"(?m)^\s*present2present histogram is as below:\s*\n([^\n]+)", fields)
        if buckets:
            for milliseconds, count in re.findall(r"(\d+)ms=(\d+)", buckets[1]):
                histogram[int(milliseconds)] += int(count)
    return histogram


def percentile(histogram, sample_count, fraction):
    rank = math.ceil(sample_count * fraction)
    for milliseconds, count in sorted(histogram.items()):
        rank -= count
        if rank <= 0:
            return milliseconds
    raise ValueError("Empty histogram")


def slowest_one_percent_fps(histogram, sample_count):
    tail_size = math.ceil(sample_count / 100)
    remaining = tail_size
    duration = 0
    for milliseconds, count in sorted(histogram.items(), reverse=True):
        take = min(count, remaining)
        duration += milliseconds * take
        remaining -= take
        if remaining == 0:
            return 1000 * tail_size / duration if duration else None
    raise ValueError("Empty histogram")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("dump", type=Path)
    parser.add_argument("--layer", required=True, help="Exact layerName from the dump")
    args = parser.parse_args()
    raw = args.dump.read_bytes()
    dump = raw.decode("utf-16" if raw.startswith((b"\xff\xfe", b"\xfe\xff")) else "utf-8-sig")
    histogram = game_histogram(dump, args.layer)
    samples = sum(histogram.values())
    if not samples:
        parser.exit(1, f"No comparable present2present data for layer {args.layer!r}.\n")

    low = slowest_one_percent_fps(histogram, samples)
    print(f"SurfaceFlinger TimeStats present2present bucket estimates for {args.layer}")
    print(f"Intervals: {samples}")
    print(f"1% low: {low:.2f} fps" if low is not None else "1% low: unavailable")
    print(f"P95: {percentile(histogram, samples, 0.95)} ms")
    print(f"P99: {percentile(histogram, samples, 0.99)} ms")
    print(f"Over 50 ms: {sum(count for ms, count in histogram.items() if ms > 50)} bucket samples")


if __name__ == "__main__":
    main()
