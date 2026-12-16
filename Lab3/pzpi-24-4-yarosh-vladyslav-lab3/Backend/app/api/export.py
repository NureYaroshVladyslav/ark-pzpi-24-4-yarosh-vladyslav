"""Server-side JSON and CSV data exports."""

import csv
import json
from datetime import date, datetime, timezone
from io import StringIO
from typing import Annotated, Literal

from fastapi import APIRouter, Depends, HTTPException, Response
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db import get_db
from app.security import CurrentUser
from app.models import DiaryEntry, Product
from app.schemas import DiaryEntryRead, ProductRead

router = APIRouter(prefix='/api/export', tags=['Export'])
DbSession = Annotated[Session, Depends(get_db)]


def _safe_cell(value: object) -> str:
    text = str(value) if value is not None else ''
    return "'" + text if text.lstrip().startswith(('=', '+', '-', '@')) else text


@router.get('')
def export_data(
    db: DbSession,
    user: CurrentUser,
    format: Literal['csv', 'json'] = 'csv',
    start_date: date | None = None,
    end_date: date | None = None,
):
    if start_date and end_date and start_date > end_date:
        raise HTTPException(
            status_code=422,
            detail='Початкова дата має бути раніше кінцевої',
        )

    statement = select(DiaryEntry).where(
        DiaryEntry.user_id == user.id
    )

    if start_date:
        statement = statement.where(DiaryEntry.date >= start_date)

    if end_date:
        statement = statement.where(DiaryEntry.date <= end_date)

    entries = db.scalars(
        statement.order_by(DiaryEntry.date, DiaryEntry.created_at)
    ).all()

    export_entries = [
        DiaryEntryRead.model_validate(entry).model_dump(mode='json')
        for entry in entries
    ]

    stamp = datetime.now(timezone.utc).isoformat()

    filename = f'smartnutrition-{start_date or "all"}-{end_date or "all"}.{format}'

    headers = {
        'Content-Disposition': f'attachment; filename="{filename}"',
        'Cache-Control': 'no-store',
    }

    if format == 'json':
        products = db.scalars(
            select(Product)
            .where(Product.user_id == user.id)
            .order_by(Product.name)
        ).all()

        dialect = db.get_bind().dialect.name

        database_name = {
            'postgresql': 'PostgreSQL',
            'sqlite': 'SQLite',
        }.get(dialect, dialect)

        return Response(
            content=json.dumps({
                'exported_at': stamp,
                'source': f'SmartNutrition FastAPI/{database_name}',
                'start_date': str(start_date) if start_date else None,
                'end_date': str(end_date) if end_date else None,
                'entries': export_entries,
                'products': [
                    ProductRead.model_validate(product).model_dump(mode='json')
                    for product in products
                ],
            }, ensure_ascii=False, indent=2),
            media_type='application/json; charset=utf-8',
            headers=headers,
        )

    stream = StringIO(newline='')
    writer = csv.writer(stream, lineterminator='\r\n')

    writer.writerow((
        'date', 'meal', 'product', 'grams',
        'calories', 'protein', 'carbs', 'fat',
    ))

    for entry in export_entries:
        writer.writerow([
            _safe_cell(entry[key])
            for key in (
                'date', 'meal', 'name', 'grams',
                'calories', 'protein', 'carbs', 'fat',
            )
        ])

    return Response(
        content='\ufeff' + stream.getvalue(),
        media_type='text/csv; charset=utf-8',
        headers=headers,
    )