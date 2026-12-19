"""Read a reproducible file-level change snapshot from an existing Git repository."""

import argparse
from dataclasses import asdict
import json
from pathlib import Path, PurePosixPath
import re
import subprocess


def git(repo: Path, *args: str) -> bytes:
    try:
        return subprocess.run(
            ["git", "-C", str(repo), *args],
            check=True,
            capture_output=True,
            timeout=30,
        ).stdout
    except subprocess.CalledProcessError as error:
        raise ValueError(error.stderr.decode("utf-8", errors="replace").strip() or "Git command failed") from error


def resolve_commit(repo: Path, ref: str) -> str:
    commit = git(repo, "rev-parse", "--verify", "--end-of-options", f"{ref}^{{commit}}").decode("ascii").strip()
    if re.fullmatch(r"(?:[0-9a-f]{40}|[0-9a-f]{64})", commit) is None:
        raise ValueError("Expected a Git commit ID")
    return commit


def change_snapshot(repo: Path, base_ref: str, target_ref: str) -> dict:
    base = resolve_commit(repo, base_ref)
    target = resolve_commit(repo, target_ref)
    raw = git(repo, "diff", "--name-status", "-z", "--find-renames=50%", "--no-ext-diff", base, target, "--")
    fields = iter(raw.decode("utf-8", errors="surrogateescape").split("\0")[:-1])
    changes = []
    for status in fields:
        path = next(fields)
        kind = status[0]
        target_path = next(fields) if kind in {"R", "C"} else path
        changes.append({
            "status": status,
            "old_path": None if kind == "A" else path,
            "new_path": None if kind == "D" else target_path,
        })
    return {"base_commit": base, "target_commit": target, "changes": changes}


SUPPORTED_EXTENSIONS = {".java": "java", ".py": "python", ".js": "javascript", ".ts": "typescript"}
MAX_FILE_BYTES = 128 * 1024
MAX_INDEXED_FILES = 200


def impact_snapshot(repo: Path, snapshot: dict, max_depth: int) -> list[dict]:
    from app.change_impact import find_dependents
    from app.models import FileInput
    from app.project_context import ProjectContextBuilder

    results = []
    for side, path_key in (("base", "old_path"), ("target", "new_path")):
        commit = snapshot[f"{side}_commit"]
        seeds = {entry[path_key] for entry in snapshot["changes"] if entry[path_key] is not None}
        entries = git(repo, "ls-tree", "-rlz", "--full-tree", commit).split(b"\0")
        eligible = []
        skipped = 0
        for entry in filter(None, entries):
            metadata, _, raw_path = entry.partition(b"\t")
            mode, kind, object_id, size = metadata.split()
            path = raw_path.decode("utf-8", errors="surrogateescape")
            language = SUPPORTED_EXTENSIONS.get(PurePosixPath(path).suffix)
            if kind != b"blob" or mode not in (b"100644", b"100755") or not language:
                continue
            if int(size) > MAX_FILE_BYTES or path.encode("utf-8", errors="replace").decode() != path:
                skipped += 1
                continue
            eligible.append((path, language, object_id))
        eligible.sort(key=lambda item: (item[0] not in seeds, item[0]))
        files = []
        for path, language, object_id in eligible[:MAX_INDEXED_FILES]:
            try:
                content = git(repo, "cat-file", "blob", object_id.decode("ascii")).decode("utf-8")
            except UnicodeDecodeError:
                skipped += 1
                continue
            files.append(FileInput(
                file_id=len(files) + 1, file_path=path, content=content,
                language=language, line_count=len(content.splitlines()),
            ))
        index = ProjectContextBuilder(files, None)
        results.append({
            "revision": side,
            "indexed_files": len(files),
            "skipped_supported_files": skipped + max(0, len(eligible) - MAX_INDEXED_FILES),
            "unindexed_changes": sorted(seeds - index.index.keys()),
            "candidates": [asdict(candidate) for candidate in find_dependents(index, seeds, max_depth)],
        })
    return results


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("repository", type=Path)
    parser.add_argument("base")
    parser.add_argument("target")
    parser.add_argument("--impact", action="store_true", help="include bounded reverse import analysis")
    parser.add_argument("--max-depth", type=int, choices=range(0, 6), default=2)
    args = parser.parse_args()
    try:
        snapshot = change_snapshot(args.repository, args.base, args.target)
        if args.impact:
            snapshot["impact"] = impact_snapshot(args.repository, snapshot, args.max_depth)
    except (OSError, ValueError, subprocess.TimeoutExpired) as error:
        parser.exit(1, f"{error}\n")
    print(json.dumps(snapshot, indent=2))


if __name__ == "__main__":
    main()
