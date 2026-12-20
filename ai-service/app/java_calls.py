"""Conservative file-level edges for same-package Java static calls."""

from collections import defaultdict

from tree_sitter_language_pack import get_parser


def add_java_static_calls(index):
    declarations = defaultdict(list)
    trees = []
    parser = get_parser("java")
    for path, file in index.files.items():
        if file.language != "java":
            continue
        root = parser.parse(file.content.encode()).root_node
        if root.has_error:
            continue
        package = next((b"".join(node.text.split()) for node in root.named_children
                        if node.type == "package_declaration"), None)
        if package is None:
            continue
        for cls in root.named_children:
            if cls.type != "class_declaration":
                continue
            name = cls.child_by_field_name("name")
            body = cls.child_by_field_name("body")
            methods = {method.child_by_field_name("name").text for method in body.named_children
                       if method.type == "method_declaration" and any(
                           child.type == "modifiers" and any(token.type == "static" for token in child.children)
                           for child in method.named_children)}
            declarations[package, name.text].append((path, methods))
        trees.append((path, package, root))
    call_edges = set()
    for path, package, root in trees:
        args = [root]
        while args:
            node = args.pop()
            args.extend(reversed(node.named_children))
            if node.type != "method_invocation":
                continue
            receiver = node.child_by_field_name("object")
            method = node.child_by_field_name("name")
            if receiver is None or receiver.type != "identifier" or method is None:
                continue
            matches = declarations.get((package, receiver.text), ())
            if len(matches) != 1:
                continue
            target, methods = matches[0]
            if target == path or method.text not in methods or target in index.edges[path]:
                continue
            index.edges[path][target] = (node.start_point.row + 1, "java_static_call")
            index.inbound[target].append(path)
            call_edges.add((path, target))
    return call_edges
