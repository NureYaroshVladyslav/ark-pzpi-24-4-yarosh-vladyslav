"""Tests for SmartNutrition administrative commands."""

import subprocess
from types import SimpleNamespace
from unittest.mock import Mock

import pytest

from app import admin


def make_args(path, database="smartnutrition"):
    return SimpleNamespace(
        host="127.0.0.1",
        port=5432,
        user="smartnutrition_test_user",
        database=database,
        file=str(path),
    )


def test_database_status():
    connection = Mock()

    connection.execute.return_value.fetchone.side_effect = [
        ("smartnutrition", "17.12"),
        (11,),
    ]

    result = admin.database_status(connection)

    assert result == {
        "database": "smartnutrition",
        "version": "17.12",
        "table_count": 11,
    }


def test_backup_creates_file(tmp_path, monkeypatch):
    path = tmp_path / "backup.dump"

    def fake_run(command, stdout, check):
        assert command[0] == "pg_dump"
        assert check is True
        stdout.write(b"test backup data")

    monkeypatch.setattr(admin.subprocess, "run", fake_run)

    admin.backup_database(make_args(path))

    assert path.exists()
    assert path.read_bytes() == b"test backup data"
    assert path.stat().st_mode & 0o777 == 0o600


def test_backup_does_not_overwrite_file(tmp_path, monkeypatch):
    path = tmp_path / "backup.dump"
    path.write_bytes(b"existing backup")

    run = Mock()
    monkeypatch.setattr(admin.subprocess, "run", run)

    with pytest.raises(FileExistsError):
        admin.backup_database(make_args(path))

    assert path.read_bytes() == b"existing backup"
    run.assert_not_called()


def test_failed_backup_removes_file(tmp_path, monkeypatch):
    path = tmp_path / "backup.dump"

    run = Mock(
        side_effect=subprocess.CalledProcessError(
            1, ["pg_dump"]
        )
    )

    monkeypatch.setattr(admin.subprocess, "run", run)

    with pytest.raises(subprocess.CalledProcessError):
        admin.backup_database(make_args(path))

    assert not path.exists()


def test_restore_rejects_main_database(tmp_path, monkeypatch):
    path = tmp_path / "backup.dump"
    path.write_bytes(b"test backup")

    run = Mock()
    monkeypatch.setattr(admin.subprocess, "run", run)

    with pytest.raises(ValueError):
        admin.restore_database(
            make_args(path, database="smartnutrition")
        )

    run.assert_not_called()


def test_restore_missing_backup(tmp_path, monkeypatch):
    path = tmp_path / "missing.dump"

    run = Mock()
    monkeypatch.setattr(admin.subprocess, "run", run)

    with pytest.raises(FileNotFoundError):
        admin.restore_database(
            make_args(
                path,
                database="smartnutrition_lab3_restore",
            )
        )

    run.assert_not_called()


def test_restore_uses_safe_options(tmp_path, monkeypatch):
    path = tmp_path / "backup.dump"
    path.write_bytes(b"test backup")

    run = Mock()
    monkeypatch.setattr(admin.subprocess, "run", run)

    admin.restore_database(
        make_args(
            path,
            database="smartnutrition_lab3_restore",
        )
    )

    run.assert_called_once()

    command = run.call_args.args[0]

    assert command[0] == "pg_restore"
    assert "smartnutrition_lab3_restore" in command
    assert "--single-transaction" in command
    assert "--exit-on-error" in command
    assert "--no-owner" in command
    assert "--no-privileges" in command
    assert "--clean" not in command
    assert str(path.resolve()) in command
    assert run.call_args.kwargs["check"] is True