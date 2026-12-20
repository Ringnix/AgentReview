"""Select dependency and symbol evidence from the parent revision only."""

from collections import Counter
from pathlib import PurePosixPath
import re

from app.change_impact import find_dependents


IDENTIFIER = re.compile(r"\b[A-Za-z_$][\w$]*\b")
HUNK = re.compile(r"^@@ -(\d+)(?:,(\d+))? \+\d+(?:,\d+)? @@")


def select_context(index, seed, patch):
    symbols = index.index[seed].symbols
    lines = index.files[seed].content.splitlines()
    changed = set()
    old_line = 0
    removed = []
    added = []
    for line in patch.splitlines():
        match = HUNK.match(line)
        if match:
            old_line = int(match[1])
        elif old_line and line.startswith("-"):
            changed.add(old_line)
            old_line += 1
            removed.append(line[1:])
        elif old_line and line.startswith("+"):
            changed.add(old_line)
            added.append(line[1:])
        elif old_line and line.startswith(" "):
            old_line += 1

    names = set()
    for line in changed:
        preceding = [(start, name) for start, name in symbols if start <= line]
        if preceding and line <= len(lines):
            start, name = max(preceding)
            if line - start <= 45:
                names.add(name)
    before = Counter(IDENTIFIER.findall(" ".join(removed)))
    after = Counter(IDENTIFIER.findall(" ".join(added)))
    changed_names = {word for word, count in (before - after + (after - before)).items()
                     if len(word) >= 4}
    names.add(PurePosixPath(seed).stem)
    names = {word for word in names if len(word) >= 4}

    inbound = {node.path: len(node.import_lines) for node in find_dependents(index, [seed], max_depth=4)}
    outbound = index.edges[seed]
    excerpts = {}
    rankings = {}
    for path in index.index:
        if path == seed:
            continue
        source_lines = index.files[path].content.splitlines()
        declaration_lines = {line for line, _ in index.index[path].symbols}
        points = []
        for number, line in enumerate(source_lines, 1):
            stripped = line.lstrip()
            if stripped.startswith(("#", "//", "/*", "*")):
                continue
            words = set(IDENTIFIER.findall(line))
            matches = words & names
            extra = words & changed_names
            quality = 3 * len(matches) + min(3, len(extra))
            if quality:
                points.append((quality + int(number in declaration_lines), number, bool(matches), bool(extra)))
        distance = inbound.get(path)
        direct = distance == 1 or path in outbound
        symbol_hit = any(point[2] for point in points)
        patch_hit = any(point[3] for point in points)
        if not (direct or (symbol_hit and (distance or patch_hit))):
            continue
        anchors = [n for _, n, _, _ in sorted(points, key=lambda point: (-point[0], point[1]))[:3]]
        if seed in index.edges[path]:
            anchors.append(index.edges[path][seed][0])
        if not anchors:
            anchors.extend(sorted(declaration_lines)[:1])
        wanted = sorted({n for anchor in anchors for n in range(max(1, anchor - 1),
                         min(len(source_lines), anchor + 1) + 1)})
        if not wanted:
            continue
        excerpt = "\n".join(f"{n}: {source_lines[n - 1].strip()[:180]}" for n in wanted)
        relation = f"dependent {distance} hop(s)" if distance else "direct dependency" if direct else "symbol and patch match"
        excerpts[path] = f"{relation}\n{excerpt}"
        rankings[path] = (int(symbol_hit and patch_hit), int(direct), int(symbol_hit),
                          max((point[0] for point in points), default=0), -(distance or 5))
    paths = sorted(excerpts, key=lambda path: tuple(-x for x in rankings[path]) + (path,))
    return paths, excerpts
