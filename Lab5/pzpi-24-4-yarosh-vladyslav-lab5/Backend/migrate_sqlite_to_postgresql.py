"""One-time local migration of SmartNutrition's SQLite backup to an empty PostgreSQL DB."""
import argparse
from datetime import datetime, timezone
from getpass import getpass
from pathlib import Path
import sqlite3

from sqlalchemy import MetaData, create_engine, inspect, select, text
from sqlalchemy.engine import URL
from app.db import Base
from app import models  # register all tables

EXPECTED = {'users', 'products', 'recipes', 'recipe_ingredients',
            'diary_entries', 'user_settings', 'app_settings'}


def normalize(value):
    if isinstance(value, datetime):
        # The existing models write UTC timestamps; SQLite drops timezone offsets.
        return value.replace(tzinfo=timezone.utc) if value.tzinfo is None else value.astimezone(timezone.utc)
    return value


def read_rows(connection, table):
    return [{k: normalize(v) for k, v in row.items()}
            for row in connection.execute(select(table)).mappings()]


def indexed(rows, table):
    keys = [column.name for column in table.primary_key.columns]
    result = {tuple(row[key] for key in keys): row for row in rows}
    if len(result) != len(rows):
        raise RuntimeError(f'Duplicate primary keys: {table.name}')
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('backup', type=Path)
    args = parser.parse_args()
    backup = args.backup.expanduser().resolve(strict=True)
    if not backup.is_file():
        raise RuntimeError('Backup must be a file')
    source = create_engine('sqlite://', creator=lambda: sqlite3.connect(backup.as_uri() + '?mode=ro', uri=True))
    target = create_engine(URL.create('postgresql+psycopg', username='smartnutrition_user',
                                      password=getpass('PostgreSQL password: '), host='127.0.0.1',
                                      port=5432, database='smartnutrition'), hide_parameters=True)
    try:
        with source.connect() as src:
            if src.exec_driver_sql('PRAGMA integrity_check').scalars().all() != ['ok']:
                raise RuntimeError('SQLite integrity check failed')
            source_meta = MetaData()
            source_meta.reflect(bind=src)
            if set(source_meta.tables) != EXPECTED or set(Base.metadata.tables) != EXPECTED:
                raise RuntimeError('Unexpected table list; no changes made')
            snapshots = {}
            for table in Base.metadata.sorted_tables:
                old = source_meta.tables[table.name]
                if set(old.c.keys()) != set(table.c.keys()):
                    raise RuntimeError(f'Column mismatch: {table.name}; no changes made')
                snapshots[table.name] = read_rows(src, old)
            with target.begin() as dst:
                dst.execute(text('SET LOCAL TIME ZONE \'UTC\''))
                if inspect(dst).get_table_names(schema='public'):
                    raise RuntimeError('Target already has tables; refusing to overwrite')
                Base.metadata.create_all(bind=dst)
                for table in Base.metadata.sorted_tables:
                    rows = snapshots[table.name]
                    if rows:
                        dst.execute(table.insert(), rows)
                # app_settings is the only integer primary key; other IDs are UUID strings.
                dst.execute(text("SELECT setval(pg_get_serial_sequence('public.app_settings', 'id'), "
                                 "GREATEST(COALESCE(MAX(id), 1), 1), COUNT(*) > 0) FROM public.app_settings"))
                for table in Base.metadata.sorted_tables:
                    before = indexed(snapshots[table.name], table)
                    after = indexed(read_rows(dst, table), table)
                    if before != after:
                        raise RuntimeError(f'Data verification failed: {table.name}')
                    print(f'{table.name}: {len(before)} -> {len(after)} OK')
            print('SUCCESS: committed and verified all 7 tables. SQLite backup unchanged.')
    finally:
        source.dispose()
        target.dispose()


if __name__ == '__main__':
    main()
