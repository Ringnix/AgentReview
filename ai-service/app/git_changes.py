"""Read a reproducible file-level change snapshot from an existing Git repository."""

from dataclasses import asdict
from pathlib import Path, PurePosixPath
import re
import subprocess


def git(repo: Path, *args: str, input_data: bytes | None = None) -> bytes:
    try:
        return subprocess.run(
            ["git", "--no-replace-objects", "--literal-pathspecs", "-C", str(repo), *args],
            input=input_data,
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


def read_blobs(repo: Path, object_ids: list[bytes]):
    if not object_ids:
        return
    data = git(repo, "cat-file", "--batch", input_data=b"\n".join(object_ids) + b"\n")
    offset = 0
    for object_id in object_ids:
        end = data.index(b"\n", offset)
        found, kind, size = data[offset:end].split()
        if found != object_id or kind != b"blob":
            raise ValueError("无法读取提交中的文件")
        offset = end + 1
        size_bytes = int(size)
        yield data[offset:offset + size_bytes]
        offset += size_bytes + 1


def impact_snapshot(repo: Path, snapshot: dict, max_depth: int, *, include_ranked_context: bool = False) -> list[dict]:
    from app.change_impact import find_dependents, recommend_tests
    from app.java_calls import add_java_static_calls
    from app.models import FileInput
    from app.project_context import ProjectContextBuilder
    from app.ranked_change_context import select_context

    results = []
    for side, path_key in (("base", "old_path"), ("target", "new_path")):
        commit = snapshot[f"{side}_commit"]
        paths_to_changes = {
            entry[path_key]: change_index
            for change_index, entry in enumerate(snapshot["changes"]) if entry[path_key] is not None
        }
        seeds = paths_to_changes.keys()
        entries = git(repo, "ls-tree", "-rlz", "--full-tree", commit).split(b"\0")
        eligible = []
        skipped = 0
        for entry in filter(None, entries):
            metadata, _, raw_path = entry.partition(b"\t")
            mode, kind, object_id, size = metadata.split()
            path = raw_path.decode("utf-8", errors="surrogateescape")
            language = SUPPORTED_EXTENSIONS.get(PurePosixPath(path).suffix.lower())
            if kind != b"blob" or mode not in (b"100644", b"100755") or not language:
                continue
            if int(size) > MAX_FILE_BYTES or path.encode("utf-8", errors="replace").decode() != path:
                skipped += 1
                continue
            eligible.append((path, language, object_id))
        eligible.sort(key=lambda item: (item[0] not in seeds, item[0]))
        files = []
        selected = eligible[:MAX_INDEXED_FILES]
        blobs = read_blobs(repo, [object_id for _, _, object_id in selected])
        for (path, language, _), blob in zip(selected, blobs, strict=True):
            try:
                content = blob.decode("utf-8")
            except UnicodeDecodeError:
                skipped += 1
                continue
            files.append(FileInput(
                file_id=len(files) + 1, file_path=path, content=content,
                language=language, line_count=len(content.splitlines()),
            ))
        index = ProjectContextBuilder(files, None)
        call_edges = add_java_static_calls(index) if any(file.language == "java" for file in files) else set()
        candidates = find_dependents(index, seeds, max_depth)
        recommendations = recommend_tests(candidates, paths_to_changes, {
            file.file_path: file.language for file in files
        })
        paths = [asdict(candidate) for candidate in candidates]
        if call_edges:
            for item in (*paths, *recommendations):
                chain = item["dependency_path"]
                item["edge_kinds"] = ["static_call" if (source, target) in call_edges else "import"
                                      for target, source in zip(chain, chain[1:])]
        results.append({
            "revision": side,
            "indexed_files": len(files),
            "skipped_supported_files": skipped + max(0, len(eligible) - MAX_INDEXED_FILES),
            "unindexed_changes": sorted(seeds - index.index.keys()),
            "candidates": paths,
            "recommended_tests": recommendations,
        })
        if include_ranked_context and side == "base":
            snippets = {}
            for seed in list(paths_to_changes)[:3]:
                if seed not in index.index:
                    continue
                patch = git(repo, "diff", "--no-ext-diff", "--no-textconv", "--no-color", "--no-renames",
                            "--unified=1", commit, snapshot["target_commit"], "--", seed)
                if not patch or len(patch) > 5500:
                    continue
                ranked, evidence = select_context(index, seed, patch.decode("utf-8", errors="replace"))
                for path in ranked[:2]:
                    if path not in seeds:
                        snippets.setdefault(path, {"path": path, "seed": seed, "excerpt": evidence[path][:500]})
            results[-1]["ranked_context"] = list(snippets.values())
    return results


HUNK = re.compile(r"^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@")
MAX_DIFF_LINES = 600


def changed_lines(repo: Path, snapshot: dict, index: int) -> dict:
    from app.change_symbols import symbols_at_lines

    if index < 0 or index >= len(snapshot["changes"]):
        raise ValueError("未找到指定的变更文件")
    change = snapshot["changes"][index]
    paths = list(dict.fromkeys(path for path in (change["old_path"], change["new_path"]) if path))
    sources = {}
    for revision, key in (("base", "old_path"), ("target", "new_path")):
        path = change[key]
        if path is None:
            continue
        entry = git(repo, "ls-tree", "-lz", snapshot[f"{revision}_commit"], "--", path)
        mode, kind, object_id, size = entry.partition(b"\t")[0].split()
        if kind != b"blob" or mode not in (b"100644", b"100755"):
            return {"lines": [], "reason": "此条目不是普通文本文件", "truncated": False}
        if int(size) > MAX_FILE_BYTES:
            return {"lines": [], "reason": "文件超过 128 KiB，未展开行级差异", "truncated": False}
        language = SUPPORTED_EXTENSIONS.get(PurePosixPath(path).suffix.lower())
        if language:
            sources[revision] = (object_id, language)
    raw = git(repo, "-c", "color.ui=false", "diff", "--no-ext-diff", "--no-textconv",
              "--no-color", "--find-renames=50%", "--unified=0", snapshot["base_commit"],
              snapshot["target_commit"], "--", *paths)
    try:
        patch = raw.decode("utf-8")
    except UnicodeDecodeError:
        return {"lines": [], "reason": "文件不是 UTF-8 文本", "truncated": False}
    lines = []
    truncated = False
    old_line = new_line = None
    for text in patch.split("\n"):
        if text.startswith("diff --git "):
            old_line = new_line = None
        hunk = HUNK.match(text)
        if hunk:
            old_line, new_line = int(hunk[1]), int(hunk[3])
        elif old_line is not None and new_line is not None and text.startswith(("+", "-")):
            if len(lines) == MAX_DIFF_LINES:
                truncated = True
                break
            if text.startswith("-"):
                lines.append({"old_line": old_line, "new_line": None, "text": text[1:]})
                old_line += 1
            else:
                lines.append({"old_line": None, "new_line": new_line, "text": text[1:]})
                new_line += 1
    for revision, line_key in (("base", "old_line"), ("target", "new_line")):
        side_lines = [line for line in lines if line[line_key] is not None]
        if revision not in sources or not side_lines:
            continue
        object_id, language = sources[revision]
        blob = next(read_blobs(repo, [object_id]))
        try:
            blob.decode("utf-8")
        except UnicodeDecodeError:
            continue
        symbols = symbols_at_lines(blob, language, {line[line_key] for line in side_lines})
        for line in side_lines:
            symbol = symbols.get(line[line_key])
            if symbol:
                line["symbol"] = asdict(symbol)
    return {"lines": lines, "reason": None if lines else "没有可展开的文本行变更", "truncated": truncated}
