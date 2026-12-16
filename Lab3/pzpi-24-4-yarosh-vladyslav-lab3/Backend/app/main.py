"""Entry point: python -m uvicorn app.main:app --reload"""
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.exception_handlers import request_validation_exception_handler
from fastapi.responses import JSONResponse
from fastapi.middleware.cors import CORSMiddleware

from app.api.products import router as products_router
from app.api.diary import router as diary_router
from app.api.analytics import router as analytics_router
from app.api.recipes import router as recipes_router
from app.api.export import router as export_router
from app.api.settings import router as settings_router
from app.api.advisor import router as advisor_router
from app.api.ocr import router as ocr_router
from app.api.measurements import router as measurements_router
from app.db import Base, engine
from app.api.auth import router as auth_router
from app.migrations import migrate_legacy_schema
from app import models  # noqa: F401; register SQLAlchemy models before create_all


@asynccontextmanager
async def lifespan(app: FastAPI):
    # Starter only: later replace create_all with Alembic migrations.
    Base.metadata.create_all(bind=engine)
    migrate_legacy_schema(engine)
    yield


app = FastAPI(title="SmartNutrition API", version="0.1.0", lifespan=lifespan)
app.add_middleware(
    CORSMiddleware,
    allow_origins=["http://127.0.0.1:5173", "http://localhost:5173"],
    allow_credentials=False,
    allow_methods=["GET", "POST", "PATCH", "DELETE", "PUT"],
    allow_headers=["Content-Type", "Authorization"],
)


@app.exception_handler(RequestValidationError)
async def validation_error(request: Request, exc: RequestValidationError):
    if request.url.path.startswith('/api/auth/'):
        # Do not echo passwords or raw request bodies in validation responses.
        return JSONResponse(status_code=422, content={'detail': [
            {'loc': list(error['loc']), 'msg': error['msg'], 'type': error['type']}
            for error in exc.errors()
        ]}, headers={'Cache-Control': 'no-store'})
    return await request_validation_exception_handler(request, exc)


@app.get("/health", tags=["Service"])
def health():
    return {"status": "ok", "service": "SmartNutrition API"}


app.include_router(auth_router)
app.include_router(products_router)
app.include_router(diary_router)
app.include_router(analytics_router)

app.include_router(recipes_router)
app.include_router(export_router)
app.include_router(settings_router)

app.include_router(advisor_router)
app.include_router(ocr_router)

app.include_router(measurements_router)
