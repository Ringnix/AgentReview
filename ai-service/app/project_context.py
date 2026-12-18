"""Build a bounded static index from uploaded text. Never load uploaded configuration as code."""

from collections import Counter, defaultdict
from dataclasses import dataclass
import json
from pathlib import PurePosixPath
import posixpath
import re
import tomllib

from tree_sitter_language_pack import get_parser

from app.models import FileInput

PROJECT_AGENT = "ProjectAnalysisAgent"
LANGUAGE_GUIDES = {
    "java": "关注空值、资源关闭、异常传播、集合及线程安全。",
    "kotlin": "关注平台类型、空值契约、结构化并发及 Java 互操作性。",
    "python": "关注可变默认值、异常处理、上下文管理器和类型假设。",
    "javascript": "关注 Promise 拒绝、隐式转换、渲染输入和动态模块边界。",
    "typescript": "关注类型收窄、运行时校验、Promise 错误传播与接口契约。",
    "jsx": "关注组件生命周期、属性契约和异步渲染。",
    "tsx": "关注组件生命周期、类型收窄、属性契约和异步渲染。",
    "vue": "关注响应式、模板绑定、props/emits 契约和侦听器清理。",
    "go": "关注 goroutine 生命周期、channel 所有权、context 取消和错误处理。",
    "rust": "关注错误传播、panic、unsafe 边界和资源生命周期。",
    "c": "关注所有权约定、边界与整数转换。",
    "cpp": "关注 RAII、迭代器失效、对象生命周期和整数转换。",
    "csharp": "关注 async 生命周期、取消传播、可空引用和 IDisposable。",
    "php": "关注类型转换、异常处理和请求边界的输入校验。",
    "ruby": "关注隐式类型、异常范围、迭代器与数据库调用。",
    "swift": "关注 Optional、Actor 隔离、任务取消和引用环。",
    "sql": "关注 NULL 语义、事务隔离、集合基数和索引适用条件。",
    "bash": "关注引用、退出状态、管道传播和参数边界。",
}
IMPORT_NODES = {
    "import_statement", "import_from_statement", "import_declaration", "import_spec",
    "using_directive", "use_declaration", "mod_item", "preproc_include", "import_header",
    "namespace_use_declaration", "import",
}
DECLARATION_NODES = {
    "function_definition", "function_declaration", "method_declaration", "class_declaration",
    "class_definition", "interface_declaration", "struct_item", "function_item", "type_spec",
}
ENTRY_NAMES = {"main", "index", "app", "application", "server", "__main__", "manage"}
FRAMEWORKS = {
    "spring-boot": "Spring Boot", "vue": "Vue", "react": "React", "vite": "Vite",
    "fastapi": "FastAPI", "django": "Django", "flask": "Flask", "express": "Express",
    "gin-gonic/gin": "Gin", "actix-web": "Actix Web", "next": "Next.js", "laravel/framework": "Laravel",
}


@dataclass(frozen=True)
class SourceIndex:
    imports: tuple[tuple[int, str], ...]
    symbols: tuple[tuple[int, str], ...]
    status: str


def index_source(file: FileInput) -> SourceIndex:
    if file.language not in LANGUAGE_GUIDES:
        return SourceIndex((), (), "UNSUPPORTED")
    grammar = {"jsx": "javascript", "csharp": "csharp"}.get(file.language, file.language)
    encoded = file.content.encode()
    tree = get_parser(grammar).parse(encoded)
    stack = [tree.root_node]
    imports = []
    symbols = []
    while stack and (len(imports) < 32 or len(symbols) < 32):
        node = stack.pop()
        if len(imports) < 32 and (node.type in IMPORT_NODES or node.type in {"call_expression", "call"}):
            value = encoded[node.start_byte:min(node.end_byte, node.start_byte + 200)].decode(errors="ignore")
            if node.type in IMPORT_NODES or value.startswith(("require(", "import(", "require ")):
                imports.append((node.start_point.row + 1, " ".join(value.split())))
        if len(symbols) < 32 and node.type in DECLARATION_NODES:
            name = node.child_by_field_name("name")
            if name is not None:
                symbols.append((node.start_point.row + 1, (name.text or b"")[:90].decode(errors="ignore")))
        stack.extend(reversed(node.named_children))
    return SourceIndex(tuple(imports), tuple(symbols), "PARTIAL" if tree.root_node.has_error else "PARSED")


class ProjectContextBuilder:
    def __init__(self, files: list[FileInput], project_name: str | None):
        self.files = {file.file_path: file for file in files}
        targets = {path: file for path, file in self.files.items() if file.target}
        self.index = {path: index_source(file) for path, file in targets.items()}
        self.root = posixpath.commonpath([posixpath.dirname(path) for path in self.files]) if self.files else ""
        self.project_name = project_name
        self.languages = dict(Counter(file.language for file in targets.values()))
        self.manifests = [path for path, file in self.files.items() if file.file_kind == "BUILD_MANIFEST"]
        self.configurations = [path for path, file in self.files.items() if file.file_kind == "CONFIG"]
        self.dependencies = {path: manifest_dependencies(self.files[path]) for path in self.manifests}
        self.frameworks = sorted({label for path in self.manifests for name, label in FRAMEWORKS.items()
                                  if re.search(r"(?<![\w-])" + re.escape(name) + r"(?![\w-])",
                                               self.files[path].content, re.I)})
        self.entries = [path for path in targets if PurePosixPath(path).stem.lower() in ENTRY_NAMES]
        aliases = defaultdict(set)
        for path in targets:
            stem = str(PurePosixPath(path).with_suffix(""))
            parts = stem.split("/")
            for start in range(len(parts)):
                fragment = parts[start:]
                for alias in {"/".join(fragment), ".".join(fragment), "::".join(fragment)}:
                    aliases[alias].add(path)
        self.edges = {path: {} for path in targets}
        for path, data in self.index.items():
            for line, value in data.imports:
                for reference in import_references(value):
                    for key in candidate_keys(path, reference):
                        matches = aliases.get(key, set()) - {path}
                        if len(matches) == 1:
                            related = next(iter(matches))
                            self.edges[path][related] = (line, reference)
                            break
        self.inbound = defaultdict(list)
        for source, links in self.edges.items():
            for target in links:
                self.inbound[target].append(source)

    def related(self, path: str) -> list[str]:
        return list(dict.fromkeys([*self.edges.get(path, {}), *self.inbound[path]]))

    def local_context(self, path: str) -> str:
        summary = self.index[path]
        details = {
            "frameworks": self.frameworks, "parse": summary.status, "imports": summary.imports[:6],
            "related": [{"path": item, "symbols": self.index[item].symbols[:4]}
                        for item in self.related(path)[:4]],
        }
        return json.dumps(details, ensure_ascii=False)[:1800]

    def overview(self) -> dict:
        modules = Counter(posixpath.dirname(path) or "." for path in self.index)
        return {
            "name": self.project_name, "root": self.root, "languages": self.languages,
            "frameworks": self.frameworks, "modules": modules.most_common(16),
            "entries": self.entries[:12], "manifests": self.manifests[:12],
            "configurations": self.configurations[:12],
            "file_manifest": [(p, f.language, f.file_kind) for p, f in list(self.files.items())[:24]],
            "dependencies": {path: names for path, names in list(self.dependencies.items())[:8] if names},
            "relationships": [(source, target, line) for source, links in self.edges.items()
                              for target, (line, _) in links.items()][:24],
            "resolved_edges": sum(map(len, self.edges.values())),
            "parse_status": dict(Counter(item.status for item in self.index.values())),
        }

    def project_windows(self, budget: int) -> list[dict]:
        ranked = sorted(self.index, key=lambda p: (-len(self.related(p)), p not in self.entries, p))
        priority = list(dict.fromkeys([
            *[p for path in ranked[:5] for p in (path, *self.related(path)[:2])],
            *self.manifests, *self.configurations, *ranked,
        ]))[:14]
        windows = []
        for path in priority:
            file = self.files[path]
            lines = file.content.split("\n")
            locations = {1}
            locations.update(line for line, _ in self.index.get(path, SourceIndex((), (), "")).symbols[:2])
            locations.update(line for line, _ in self.edges.get(path, {}).values())
            for start in sorted(locations)[:4]:
                excerpt = "\n".join(lines[start - 1:start + 17])[:700]
                window = {"file_path": path, "start_line": start, "text": excerpt}
                size = len(json.dumps(window, ensure_ascii=False))
                if excerpt and size <= budget:
                    windows.append(window)
                    budget -= size + 2
        return windows


def manifest_dependencies(file: FileInput) -> list[str]:
    name = PurePosixPath(file.file_path).name.lower()
    try:
        if name in {"package.json", "composer.json"}:
            manifest = json.loads(file.content)
            if not isinstance(manifest, dict):
                return []
            groups = ("dependencies", "devDependencies", "peerDependencies", "require", "require-dev")
            return [key[:120] for group in groups if isinstance(manifest.get(group), dict)
                    for key in manifest[group]][:24]
        if name in {"cargo.toml", "pyproject.toml"}:
            manifest = tomllib.loads(file.content)
            if name == "cargo.toml":
                return list(manifest.get("dependencies", {}))[:24]
            project = manifest.get("project", {})
            items = project.get("dependencies", []) if isinstance(project, dict) else []
            return [dependency_name(item) for item in items[:24] if isinstance(item, str)]
    except (ValueError, RecursionError, TypeError):
        return []
    if name == "requirements.txt":
        return [dependency_name(line) for line in file.content.splitlines()
                if re.match(r"^[a-zA-Z0-9]", line)][:24]
    if name == "pom.xml":
        return re.findall(r"<dependency>\s*(?:<groupId>[^<]+</groupId>\s*)?<artifactId>([\w.-]+)</artifactId>",
                          file.content)[:24]
    return []


def dependency_name(requirement: str) -> str:
    match = re.match(r"[\w.-]+", requirement)
    return match.group()[:120] if match else ""


def import_references(value: str) -> list[str]:
    quoted = re.findall(r"""['"]([^'"]{1,140})['"]""", value)
    if quoted:
        return quoted
    value = re.sub(r"^(?:from|import|use|using|mod)\s+(?:static\s+)?", "", value)
    return re.findall(r"[\w.:/]+", value)[:8]


def candidate_keys(path: str, reference: str) -> list[str]:
    if reference.startswith(("./", "../")):
        target = posixpath.normpath(posixpath.join(posixpath.dirname(path), reference))
        plain = str(PurePosixPath(target).with_suffix("")) if PurePosixPath(target).suffix else target
        return [target, plain, f"{plain}/index", f"{plain}/__init__"]
    return [reference, reference.removesuffix(".*"), reference.rpartition(".")[0]]
