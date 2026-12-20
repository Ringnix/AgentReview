from experiments.change_context_diagnostics import distances
from experiments.compare_change_context import STRATEGIES, diagnose_dependencies, score, summarize


def test_score_penalizes_unknown_or_wrong_kind_ids_and_deduplicates_predictions():
    inventory = {"src/a.py": ("files", ""), "tests/test_a.py": ("tests", "")}
    truth = {"files": ["src/a.py"], "tests": ["tests/test_a.py"]}
    result = score('{"files":[1,1,2,999],"tests":[]}', {1: "src/a.py", 2: "tests/test_a.py"}, inventory, truth)
    assert result["files"] == {
        "ids": [1, 2, 999], "predicted": ["src/a.py"], "invalid": 2, "tp": 1, "fp": 2, "fn": 0,
    }
    assert result["tests"]["fn"] == 1


def test_summary_keeps_only_complete_pairs_and_does_not_invent_zero_denominator_scores():
    row = {
        "scores": {"files": {"tp": 1, "fp": 2, "fn": 3}, "tests": {"tp": 0, "fp": 0, "fn": 0}},
        "prompt_tokens": 25, "completion_tokens": 5, "total_tokens": 30,
        "selection_seconds": 0.2, "budget_seconds": 0.3, "inference_seconds": 1, "elapsed_seconds": 1.5,
    }
    trials = [{"case": "paired", "strategy": strategy} | row for strategy in STRATEGIES]
    trials.extend([{"case": "missing", "strategy": "diff"} | row,
                   {"case": "missing", "strategy": "dependency", "error": "http_429"}])
    cases, result = summarize(trials)
    assert cases == ["paired"]
    assert result["diff"]["files"] == {
        "tp": 1, "fp": 2, "fn": 3, "precision": 0.333333, "recall": 0.25, "f1": 0.285714,
    }
    assert result["diff"]["tests"]["precision"] is None
    assert result["dependency"]["failures"] == {"http_429": 1}


def test_diagnostics_distinguish_retrieval_excerpts_and_predictions():
    case = {"id": "example", "repository": "repo", "truth": {"files": ["a", "b"], "tests": ["c"]}}
    rows = [
        {"case": "example", "strategy": "diff", "scores": {
            "files": {"predicted": ["b"]}, "tests": {"predicted": []}}},
        {"case": "example", "strategy": "dependency", "context_candidate_paths": ["a", "c"],
         "context_paths": ["a"], "scores": {"files": {"predicted": []}, "tests": {"predicted": ["c"]}}},
    ]
    assert [(row["path"], row["graph_candidate"], row["in_prompt"], row["diff_hit"], row["dependency_hit"])
            for row in diagnose_dependencies(rows, [case], ["example"])] == [
                ("a", True, True, False, False), ("b", False, False, True, False), ("c", True, False, False, True),
            ]


def test_distance_uses_shortest_import_path_and_ignores_cycles():
    graph = {"seed": ["a", "b"], "a": ["c"], "b": ["d"], "c": ["d", "seed"], "d": ["d"]}
    assert distances(graph, "seed") == {"seed": 0, "a": 1, "b": 1, "c": 2, "d": 2}
