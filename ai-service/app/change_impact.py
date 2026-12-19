"""Deterministic impact candidates over the existing project dependency index."""

from collections import deque
from dataclasses import dataclass
from typing import Iterable

from app.project_context import ProjectContextBuilder


@dataclass(frozen=True)
class ImpactCandidate:
    path: str
    dependency_path: tuple[str, ...]
    import_lines: tuple[int, ...]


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
