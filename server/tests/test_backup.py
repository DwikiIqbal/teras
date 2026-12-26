import os
import shutil
import subprocess
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[1]
BASH = shutil.which("bash")

pytestmark = pytest.mark.skipif(BASH is None, reason="bash not available")


def _run(tmp_path: Path, dump_script: str) -> subprocess.CompletedProcess:
    fakebin = tmp_path / "bin"
    fakebin.mkdir(exist_ok=True)
    (fakebin / "pg_dump").write_text("#!/bin/sh\n" + dump_script, newline="\n")
    (fakebin / "pg_dump").chmod(0o755)
    out = tmp_path / "backups"
    out.mkdir(exist_ok=True)
    env = {**os.environ, "BACKUP_DIR": out.as_posix(), "PATH": f"{fakebin.as_posix()}:{os.environ.get('PATH', '')}"}
    script = (ROOT / "backup" / "backup.sh").as_posix()
    return subprocess.run([BASH, "-c", f'export PATH="{fakebin.as_posix()}:$PATH"; sh "{script}"'],
                          env=env, capture_output=True, text=True)


def _dumps(tmp_path: Path):
    return sorted(p.name for p in (tmp_path / "backups").glob("pp-*.sql.gz"))


def test_failed_dump_leaves_no_file_and_fails(tmp_path):
    r = _run(tmp_path, 'echo "connection refused" >&2; exit 1\n')
    assert r.returncode != 0
    assert _dumps(tmp_path) == []
    assert list((tmp_path / "backups").glob("*.part")) == []


def test_failed_dump_does_not_rotate_old_backups(tmp_path):
    out = tmp_path / "backups"
    out.mkdir()
    for i in range(14):
        (out / f"pp-202612{i + 1:02d}-0230.sql.gz").write_bytes(b"x" * 2000)
    _run(tmp_path, "exit 1\n")
    assert _dumps(tmp_path) == [f"pp-202612{i + 1:02d}-0230.sql.gz" for i in range(14)]


def test_good_dump_is_written(tmp_path):
    r = _run(tmp_path, 'i=0; while [ $i -lt 200 ]; do echo "INSERT INTO t VALUES ($i);"; i=$((i+1)); done\n')
    assert r.returncode == 0, r.stderr
    assert len(_dumps(tmp_path)) == 1
