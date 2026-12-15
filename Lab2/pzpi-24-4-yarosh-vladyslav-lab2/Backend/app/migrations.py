"""Update existing database schema without deleting records."""
from sqlalchemy import inspect
from sqlalchemy.engine import Engine
from app.product_categories import CATEGORY_CHECK


def migrate_legacy_schema(engine: Engine) -> None:
    with engine.begin() as conn:
        # Existing accounts start with a baseline revision, regardless of the
        # number of products already saved. Partial legacy schemas may lack users.
        if inspect(conn).has_table("users"):
            user_columns = {column["name"] for column in inspect(conn).get_columns("users")}
            if "catalog_version" not in user_columns:
                conn.exec_driver_sql(
                    "ALTER TABLE users ADD COLUMN catalog_version INTEGER NOT NULL DEFAULT 1"
                )

        for table in ("products", "diary_entries", "recipes"):
            columns = {
                column["name"]
                for column in inspect(conn).get_columns(table)
            }
            if "user_id" not in columns:
                if engine.dialect.name != "sqlite":
                    raise RuntimeError(
                        "Legacy migration is supported only for SQLite"
                    )
                conn.exec_driver_sql(
                    f"ALTER TABLE {table} "
                    "ADD COLUMN user_id VARCHAR(36) REFERENCES users(id)"
                )
            conn.exec_driver_sql(
                f"CREATE INDEX IF NOT EXISTS ix_{table}_user_id "
                f"ON {table} (user_id)"
            )

        # Add barcode support to the existing products table.
        columns = {
            column["name"]
            for column in inspect(conn).get_columns("products")
        }
        if "barcode" not in columns:
            if engine.dialect.name != "sqlite":
                raise RuntimeError(
                    "Barcode migration is supported only for SQLite"
                )
            conn.exec_driver_sql(
                "ALTER TABLE products ADD COLUMN barcode VARCHAR(14)"
            )
        conn.exec_driver_sql(
            "CREATE UNIQUE INDEX IF NOT EXISTS "
            "ux_products_user_barcode "
            "ON products (user_id, barcode)"
        )

        # Preserve existing entries; initialize their version to 1.
        columns = {column["name"] for column in inspect(conn).get_columns("diary_entries")}
        if "version" not in columns:
            conn.exec_driver_sql("ALTER TABLE diary_entries ADD COLUMN version INTEGER NOT NULL DEFAULT 1")

        # Startup creates missing tables before migration. Partial legacy schemas
        # may not contain the IoT table yet; defer only this foreign-key migration.
        if inspect(conn).has_table("weight_measurements"):
            if "measurement_id" not in columns:
                conn.exec_driver_sql("ALTER TABLE diary_entries ADD COLUMN measurement_id VARCHAR(36) REFERENCES weight_measurements(id)")
            if "measurement_source" not in columns:
                conn.exec_driver_sql("ALTER TABLE diary_entries ADD COLUMN measurement_source VARCHAR(20)")
            conn.exec_driver_sql("CREATE UNIQUE INDEX IF NOT EXISTS ux_diary_measurement ON diary_entries (measurement_id)")

        # Existing catalog values have no reliable recorded provenance.
        columns = {column["name"] for column in inspect(conn).get_columns("products")}
        if "value_source" not in columns:
            conn.exec_driver_sql(
                "ALTER TABLE products ADD COLUMN value_source VARCHAR(20) "
                "NOT NULL DEFAULT 'unknown' "
                "CONSTRAINT ck_product_value_source "
                "CHECK (value_source IN ('unknown', 'manual', 'ocr_reviewed'))"
            )

        # Older clients and records have no assigned category.
        if "category" not in columns:
            conn.exec_driver_sql(
                "ALTER TABLE products ADD COLUMN category VARCHAR(20) "
                "NOT NULL DEFAULT 'other' "
                "CONSTRAINT ck_product_category "
                f"CHECK ({CATEGORY_CHECK})"
            )
