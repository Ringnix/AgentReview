"""Deterministic impact candidates over the existing project dependency index."""

from collections import deque
from dataclasses import dataclass
from pathlib import PurePosixPath
from typing import Iterable

from app.project_context import ProjectContextBuilder


@dataclass(frozen=True)
class ImpactCandidate:
    path: str
    dependency_path: tuple[str, ...]
    import_lines: tuple[int, ...]


def test_file_convention(path: str, language: str) -> str | None:
    file = PurePosixPath(path)
    stem = file.stem
    if language == "python" and (stem.startswith("test_") or stem.endswith("_test")):
        return "python"
    if language == "java" and (stem.startswith("Test") or stem.endswith(("Test", "Tests", "TestCase", "IT"))):
        return "java"
    if language in {"javascript", "typescript"} and (
        stem.endswith((".test", ".spec")) or "__tests__" in file.parts[:-1]
    ):
        return "js-ts"
    return None


def recommend_tests(
    candidates: list[ImpactCandidate], paths_to_changes: dict[str, int], languages: dict[str, str]
) -> list[dict]:
    direct = [ImpactCandidate(path, (path,), ()) for path in sorted(paths_to_changes)]
    recommendations = []
    for candidate in (*direct, *candidates):
        convention = test_file_convention(candidate.path, languages.get(candidate.path, ""))
        if convention is None:
            continue
        recommendations.append({
            "path": candidate.path,
            "dependency_path": candidate.dependency_path,
            "import_lines": candidate.import_lines,
            "convention": convention,
            "change_index": paths_to_changes[candidate.dependency_path[0]],
        })
    return recommendations


def find_dependents(
    index: ProjectContextBuilder, changed_paths: Iterable[str], max_depth: int = 2
) -> list[ImpactCandidate]:
    if max_depth < 0:
        raise ValueError("max_depth must be nonnegative")
    seeds = sorted(set(changed_paths) & index.index.keys())
    visited = set(seeds)
    queue = deque(ImpactCandidate(seed, (seed,), ()) for seed in seeds)
    candidates = []
    while queue:
        current = queue.popleft()
        if len(current.import_lines) >= max_depth:
            continue
        for dependent in sorted(index.inbound.get(current.path, ())):
            if dependent in visited:
                continue
            visited.add(dependent)
            line, _ = index.edges[dependent][current.path]
            candidate = ImpactCandidate(
                dependent,
                (*current.dependency_path, dependent),
                (*current.import_lines, line),
            )
            candidates.append(candidate)
            queue.append(candidate)
    return candidates
