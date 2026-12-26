"""Audit pinned commits and time context selection without calling a model."""
import argparse
import csv
from pathlib import Path
import subprocess
import sys
from time import perf_counter

ROOT = Path(__file__).resolve().parents[3]
if not (ROOT / "ai-service").is_dir():
    ROOT /= "AgentReview"
sys.path.insert(0, str(ROOT / "ai-service"))
from app.change_impact import find_dependents
from app.git_changes import change_snapshot, changed_lines
from app.java_calls import add_java_static_calls
from app.ranked_change_context import select_context
from experiments.compare_change_context import dependency_index, load_cases, obtain_repository, prepare

PLAN = ROOT / "docs/毕业设计/对照实验"


def write_csv(path, rows):
    with path.open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, rows[0].keys())
        writer.writeheader()
        writer.writerows(rows)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("cache", type=Path)
    ap.add_argument("output", type=Path)
    ap.add_argument("--fetch", action="store_true")
    args = ap.parse_args()
    args.output.mkdir(exist_ok=True, parents=True)
    samples, trials, example = [], [], []
    plans = {name: load_cases(PLAN / f"cases-{name}.json") for name in ("expanded", "holdout", "confirm")}
    configs = {repo: config for p in plans.values() for repo, config in p["repositories"].items()}
    repos = {repo: obtain_repository(args.cache, repo, config, [case for p in plans.values()
             for case in p["cases"] if case["repository"] == repo], args.fetch)
             for repo, config in configs.items()}
    for name, plan in plans.items():
        for case in plan["cases"]:
            repo_name = case["repository"]
            config = plan["repositories"][repo_name]
            repo = repos[repo_name]
            ids, contents, task = prepare(repo, config, case)
            del ids
            seed = case["seed"]
            language = config["language"]
            patch = task.partition("\nPATCH\n")[2].rpartition("\nINVENTORY\n")[0]
            snapshot = change_snapshot(repo, case["base"], case["target"])
            idx = next(i for i, entry in enumerate(snapshot["changes"]) if seed in (entry["new_path"],entry["old_path"]))
            located = changed_lines(repo, snapshot, idx)["lines"]
            row = dict(cohort=name, case=case["id"], repo=repo_name, language=language, seed=seed,
                       base=case["base"], target=case["target"], changed_files=len(snapshot["changes"]),
                       seed_lines=len(located), with_declaration=sum(bool(x.get("symbol")) for x in located),
                       files_ref=len(case["truth"]["files"]), tests_ref=len(case["truth"]["tests"]))
            reference = {k: set(case["truth"][k]) for k in ("files", "tests")}
            reference_result = None
            for run in range(1, 4):
                start = perf_counter()
                graph = dependency_index(contents, language)
                reverse = {n.path for n in find_dependents(graph, [seed], max_depth=2)}
                reverse_ms = (perf_counter() - start)*1000
                start = perf_counter()
                graph = dependency_index(contents, language)
                if language == "java":
                    add_java_static_calls(graph)
                ranked, _ = select_context(graph, seed, patch)
                ranked_ms = (perf_counter() - start)*1000
                ranked_count = len(ranked)
                ranked = set(ranked[:16])
                result = dict(reverse_count=len(reverse), ranked_count=ranked_count,
                              files_reverse=len(reverse & reference["files"]), tests_reverse=len(reverse & reference["tests"]),
                              files_ranked=len(ranked & reference["files"]), tests_ranked=len(ranked & reference["tests"]))
                if reference_result is not None and result != reference_result:
                    raise RuntimeError(f"Unstable selection in {case['id']}")
                reference_result = result
                trials.append(dict(cohort=name, case=case["id"], repo=repo_name, language=language,
                                   run=run, reverse_ms=round(reverse_ms,3), ranked_ms=round(ranked_ms,3)))
            samples.append(row | reference_result)
            if case["id"] == "click-help-option":
                example = [dict(path=seed, **{k:v for k,v in line.items() if k != "symbol"},
                                declaration=(line.get("symbol") or {}).get("name","")) for line in located]
    if len({r["target"] for r in samples}) != len(samples):
        raise RuntimeError("Commit sets overlap")
    write_csv(args.output/"逐提交.csv",samples)
    write_csv(args.output/"离线三轮耗时.csv",trials)
    write_csv(args.output/"Click样例行.csv",example)
    print(subprocess.check_output(["git","-C",str(ROOT),"rev-parse","HEAD"],text=True).strip(),len(samples),len(trials))


if __name__ == "__main__":
    main()
