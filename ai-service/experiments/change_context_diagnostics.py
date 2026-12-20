"""Audit reference paths against both directions of the original static import graph."""

import argparse
from collections import deque
import csv
import hashlib
import json
from pathlib import Path

from experiments.compare_change_context import (
    EXCERPT_CHARS, EXCERPT_LINES, dependency_index, load_cases, obtain_repository, prepare,
)


def distances(neighbors, seed):
    result = {seed: 0}
    pending = deque([seed])
    while pending:
        path = pending.popleft()
        for adjacent in neighbors.get(path, ()):
            if adjacent not in result:
                result[adjacent] = result[path] + 1
                pending.append(adjacent)
    return result


def has_declaration_excerpt(content, symbols):
    lines = content.splitlines()[:EXCERPT_LINES]
    declarations = {line for line, _ in symbols}
    offset = 0
    for number, line in enumerate(lines, 1):
        if offset >= EXCERPT_CHARS:
            break
        if number in declarations and offset + len(line) <= EXCERPT_CHARS:
            return True
        offset += len(line) + 1
    return False


def audit(plan, run, cache):
    cases = plan["cases"]
    repos = {name: obtain_repository(cache, name, config, [case for case in cases if case["repository"] == name],
                                     fetch=False) for name, config in plan["repositories"].items()}
    for case in cases:
        if case["id"] not in run["scored_cases"]:
            continue
        name = case["repository"]
        config = plan["repositories"][name]
        _, inventory, _ = prepare(repos[name], config, case)
        graph = dependency_index(inventory, config["language"])
        reverse = distances(graph.inbound, case["seed"])
        forward = distances(graph.edges, case["seed"])
        for row in run["dependency_diagnostics"]:
            if row["case"] != case["id"]:
                continue
            path = row["path"]
            hops = reverse.get(path)
            if (hops is not None and hops <= 2) != row["graph_candidate"]:
                raise ValueError(f"Recorded candidate membership changed for {case['id']} {path}")
            declarations = has_declaration_excerpt(inventory[path][1], graph.index[path].symbols) if row["in_prompt"] else None
            yield row | {"language": config["language"], "reverse_hops": hops, "forward_hops": forward.get(path),
                         "excerpt_has_declaration": declarations}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cases", required=True, type=Path)
    parser.add_argument("--cache", required=True, type=Path)
    parser.add_argument("--results", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    run = json.loads(args.results.read_text(encoding="utf-8"))
    if hashlib.sha256(args.cases.read_bytes()).hexdigest() != run["cases_digest"]:
        parser.error("Case manifest does not match the recorded run")
    fields = ["language", "repository", "case", "kind", "path", "reverse_hops", "forward_hops",
              "graph_candidate", "in_prompt", "excerpt_has_declaration", "diff_hit", "dependency_hit"]
    with args.output.open("w", encoding="utf-8", newline="") as output:
        writer = csv.DictWriter(output, fieldnames=fields)
        writer.writeheader()
        writer.writerows(audit(load_cases(args.cases), run, args.cache))


if __name__ == "__main__":
    main()
