from pathlib import Path
import subprocess

import pytest

from app.change_impact import ImpactCandidate, find_dependents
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
