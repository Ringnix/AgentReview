"""Relate changed lines to their innermost named source declaration."""

from bisect import bisect_left, bisect_right
from dataclasses import dataclass

from tree_sitter_language_pack import get_parser


KINDS = {
    "function_definition": "function",
    "function_declaration": "function",
    "generator_function_declaration": "function",
    "method_definition": "method",
    "method_declaration": "method",
    "constructor_declaration": "method",
    "compact_constructor_declaration": "method",
    "class_definition": "class",
    "class_declaration": "class",
    "abstract_class_declaration": "class",
    "interface_declaration": "interface",
    "record_declaration": "class",
    "enum_declaration": "class",
}
CONTAINERS = {"class", "interface"}


@dataclass(frozen=True)
class ChangedSymbol:
    name: str
    kind: str
    start_line: int
    end_line: int


def symbols_at_lines(source: bytes, language: str, lines: set[int]) -> dict[int, ChangedSymbol]:
    if not lines:
        return {}
    requested = sorted(lines)
    matches: dict[int, tuple[int, ChangedSymbol | None]] = {}
    root = get_parser(language).parse(source).root_node
    stack = [(root, (), None)]
    while stack:
        node, parents, parent_kind = stack.pop()
        span = node.parent if node.parent and node.parent.type == "decorated_definition" else node
        start = span.start_point.row + 1
        end = span.end_point.row + int(span.end_point.column > 0)
        lo = bisect_left(requested, start)
        hi = bisect_right(requested, end)
        if lo == hi:
            continue
        kind = KINDS.get(node.type)
        name_node = node.child_by_field_name("name") if kind else None
        if node.type == "variable_declarator" and language in {"javascript", "typescript"}:
            value = node.child_by_field_name("value")
            if value is not None and value.type in {"arrow_function", "function_expression", "generator_function"}:
                kind = "function"
                name_node = node.child_by_field_name("name")
        if name_node is not None and not name_node.is_missing:
            if kind == "function" and parent_kind in CONTAINERS:
                kind = "method"
            parents = (*parents, source[name_node.start_byte:name_node.end_byte].decode("utf-8"))
            symbol = ChangedSymbol(".".join(parents), kind, start, end)
            for line in requested[lo:hi]:
                depth = len(parents)
                previous_depth, previous = matches.get(line, (0, None))
                if depth > previous_depth:
                    matches[line] = (depth, symbol)
                elif depth == previous_depth and previous != symbol:
                    matches[line] = (depth, None)
            parent_kind = kind
        stack.extend((child, parents, parent_kind) for child in reversed(node.named_children))
    return {line: symbol for line, (_, symbol) in matches.items() if symbol is not None}
