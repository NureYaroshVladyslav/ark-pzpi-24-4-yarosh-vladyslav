"""Administrative commands for SmartNutrition."""

import argparse
import os
import subprocess
from getpass import getpass
from pathlib import Path

import psycopg


def database_status(connection):
    database, version = connection.execute(
        "SELECT current_database(), "
        "current_setting('server_version')"
    ).fetchone()

    table_count = connection.execute(
        "SELECT COUNT(*) FROM information_schema.tables "
        "WHERE table_schema = 'public' "
        "AND table_type = 'BASE TABLE'"
    ).fetchone()[0]

    return {
        "database": database,
        "version": version,
        "table_count": table_count,
    }


def backup_database(args):
    path = Path(args.file).expanduser()

    command = [
        "pg_dump",
        "--host", args.host,
        "--port", str(args.port),
        "--username", args.user,
        "--dbname", args.database,
        "--format", "custom",
        "--password",
    ]

    fd = os.open(
        path,
        os.O_WRONLY | os.O_CREAT | os.O_EXCL,
        0o600,
    )

    try:
        with os.fdopen(fd, "wb") as output:
            subprocess.run(
                command,
                stdout=output,
                check=True,
            )
    except BaseException:
        path.unlink(missing_ok=True)
        raise

    print("Backup created successfully.")
    print(f"File: {path}")
    print(f"Size: {path.stat().st_size} bytes")


def restore_database(args):
    if args.database != "smartnutrition_lab3_restore":
        raise ValueError(
            "Restore is allowed only in the dedicated restore database."
        )

    path = Path(args.file).expanduser()

    if not path.is_file():
        raise FileNotFoundError("Backup file not found.")

    command = [
        "pg_restore",
        "--host", args.host,
        "--port", str(args.port),
        "--username", args.user,
        "--dbname", args.database,
        "--no-owner",
        "--no-privileges",
        "--single-transaction",
        "--exit-on-error",
        "--password",
        str(path.resolve()),
    ]

    subprocess.run(command, check=True)

    print("Database restored successfully.")
    print(f"Database: {args.database}")
    print(f"Source: {path}")


def main():
    parser = argparse.ArgumentParser(
        description="SmartNutrition administration"
    )

    parser.add_argument(
        "command",
        choices=["status", "backup", "restore"],
    )
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=5432)
    parser.add_argument("--database", required=True)
    parser.add_argument("--user", required=True)
    parser.add_argument("--file")

    args = parser.parse_args()

    if args.command == "backup":
        if not args.file:
            parser.error("--file is required for backup")

        try:
            backup_database(args)
        except (OSError, subprocess.CalledProcessError):
            print("Backup failed.")
            return 1

        return 0

    if args.command == "restore":
        if not args.file:
            parser.error("--file is required for restore")

        try:
            restore_database(args)
        except (ValueError, OSError, subprocess.CalledProcessError):
            print("Restore failed.")
            return 1

        return 0
    password = getpass("PostgreSQL password: ")

    try:
        with psycopg.connect(
            host=args.host,
            port=args.port,
            dbname=args.database,
            user=args.user,
            password=password,
            connect_timeout=5,
        ) as connection:
            connection.read_only = True
            status = database_status(connection)

        print("SmartNutrition administration")
        print("Connection: OK")
        print(f"Database: {status['database']}")
        print(f"PostgreSQL: {status['version']}")
        print(f"Tables: {status['table_count']}")

    except psycopg.Error:
        print("Database connection or query failed.")
        return 1

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
