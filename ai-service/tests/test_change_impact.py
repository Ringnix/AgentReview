from pathlib import Path
import subprocess

import pytest

from app.change_impact import ImpactCandidate, find_dependents, recommend_tests
from app.change_report import build_packet
from app.change_symbols import ChangedSymbol, symbols_at_lines
from app.models import FileInput
from app.project_context import ProjectContextBuilder
from app.git_changes import changed_lines, change_snapshot, impact_snapshot


def test_snapshot_resolves_commits_and_tracks_a_rename(tmp_path: Path):
    def git(*args):
        return subprocess.check_output(["git", "-C", str(tmp_path), *args]).decode().strip()

    git("init", "-q")
    git("config", "user.email", "fixture@example.test")
    git("config", "user.name", "Fixture")
    git("config", "commit.gpgsign", "false")
    (tmp_path / "old file.py").write_text("answer = 42\n", encoding="utf-8")
    (tmp_path / "service.py").write_text("answer = 42\n", encoding="utf-8")
    (tmp_path / "client.py").write_text("import service\n", encoding="utf-8")
    git("add", ".")
    git("commit", "-qm", "base")
    git("mv", "old file.py", "new file.py")
    git("commit", "-qm", "rename")
    (tmp_path / "new file.py").write_text("uncommitted\n", encoding="utf-8")

    assert change_snapshot(tmp_path, "HEAD^", "HEAD") == {
        "base_commit": git("rev-parse", "HEAD^"),
        "target_commit": git("rev-parse", "HEAD"),
        "changes": [{"status": "R100", "old_path": "old file.py", "new_path": "new file.py"}],
    }
    with pytest.raises(ValueError):
        change_snapshot(tmp_path, "--help", "HEAD")

    git("rm", "service.py")
    git("commit", "-qm", "delete")
    impact = impact_snapshot(tmp_path, change_snapshot(tmp_path, "HEAD^", "HEAD"), max_depth=1)
    assert impact[0]["candidates"] == [{
        "path": "client.py", "dependency_path": ("service.py", "client.py"), "import_lines": (1,),
    }]
    assert impact[1]["candidates"] == []
    packet = build_packet(tmp_path, "HEAD^", "HEAD")
    assert packet.details["ranked_base_context"] == [{
        "path": "client.py", "seed": "service.py",
        "excerpt": "dependent 1 hop(s)\n1: import service",
    }]
    assert "client.py" not in {item["path"] for item in packet.evidence.values()}
    assert changed_lines(tmp_path, change_snapshot(tmp_path, "HEAD^", "HEAD"), 0) == {
        "lines": [{"old_line": 1, "new_line": None, "text": "answer = 42"}],
        "reason": None,
        "truncated": False,
    }


def test_reverse_dependency_paths_keep_edge_evidence_and_depth_limit():
    files = [
        FileInput(file_id=1, file_path="service.py", content="value = 1\n", line_count=1, language="python"),
        FileInput(file_id=2, file_path="handler.py", content="\nimport service\n", line_count=2, language="python"),
        FileInput(file_id=3, file_path="test_handler.py", content="import handler\n", line_count=1, language="python"),
    ]
    index = ProjectContextBuilder(files, None)
    direct = ImpactCandidate("handler.py", ("service.py", "handler.py"), (2,))
    indirect = ImpactCandidate("test_handler.py", ("service.py", "handler.py", "test_handler.py"), (2, 1))
    assert find_dependents(index, ["service.py"], max_depth=1) == [direct]
    assert find_dependents(index, ["service.py"]) == [direct, indirect]
    assert find_dependents(index, ["missing.py"]) == []


@pytest.mark.parametrize(("language", "source", "line", "symbol"), [
    ("java", b"class S {\n  S() {}\n}\n", 2, ChangedSymbol("S.S", "method", 2, 2)),
    ("javascript", b"export class S {\n  run() { return 1 }\n}\n", 2, ChangedSymbol("S.run", "method", 2, 2)),
    ("typescript", b"export const run = () => {\n  return 1\n}\n", 2, ChangedSymbol("run", "function", 1, 3)),
    ("python", b"class S:\n    @staticmethod\n    def run():\n        pass\n", 2, ChangedSymbol("S.run", "method", 2, 4)),
    ("python", b"class S:\n    x = 1\n", 2, ChangedSymbol("S", "class", 1, 2)),
])
def test_maps_to_most_specific_declaration(language, source, line, symbol):
    assert symbols_at_lines(source, language, {line}) == {line: symbol}


def test_does_not_guess_between_declarations_on_the_same_line():
    source = b"function first() {} function second() {}\n"
    assert symbols_at_lines(source, "javascript", {1}) == {}


def test_recommends_directly_changed_test_and_excludes_non_test_dependents():
    source = "src/service.ts"
    direct = "src/service.spec.ts"
    dependent = "src/consumer.test.ts"
    helper = "src/helper.ts"
    recommendations = recommend_tests(
        [ImpactCandidate(helper, (source, helper), (1,)),
         ImpactCandidate(dependent, (source, helper, dependent), (1, 5))],
        {source: 0, direct: 1},
        {path: "typescript" for path in (source, direct, dependent, helper)},
    )
    assert [(item["path"], item["change_index"], item["import_lines"]) for item in recommendations] == [
        (direct, 1, ()), (dependent, 0, (1, 5)),
    ]


def test_java_static_invocation_adds_same_package_edge_without_guessing_instance_calls():
    from app.java_calls import add_java_static_calls

    paths = {
        "Service.java": "package example; class Service { static int size() {return 2;} }",
        "ServiceTest.java": "package example; class ServiceTest { int test() { return Service.size(); } }",
        "Other.java": "package other; class Other { int test() { return Service.size(); } }",
    }
    files = [FileInput(file_id=i, file_path=path, content=source, line_count=1, language="java")
             for i, (path, source) in enumerate(paths.items(), 1)]
    index = ProjectContextBuilder(files, None)
    assert add_java_static_calls(index) == {("ServiceTest.java", "Service.java")}
    assert find_dependents(index, ["Service.java"]) == [
        ImpactCandidate("ServiceTest.java", ("Service.java", "ServiceTest.java"), (1,))
    ]
