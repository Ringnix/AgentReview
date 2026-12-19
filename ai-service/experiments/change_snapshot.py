"""Print a reproducible change snapshot for a local Git repository."""

import argparse
import json
from pathlib import Path
import subprocess

from app.git_changes import change_snapshot, impact_snapshot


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
