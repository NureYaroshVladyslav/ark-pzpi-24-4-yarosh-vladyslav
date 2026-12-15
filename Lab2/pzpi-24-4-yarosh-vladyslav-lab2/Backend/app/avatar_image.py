"""Validate, resize and re-encode private profile images."""
from io import BytesIO

from fastapi import HTTPException
from PIL import Image, ImageOps, UnidentifiedImageError

MAX_AVATAR_BYTES = 5 * 1024 * 1024
MAX_AVATAR_PIXELS = 16_000_000
AVATAR_SIDE = 512
ALLOWED_FORMATS = {"JPEG", "PNG", "WEBP"}


def normalize_avatar(data: bytes) -> bytes:
    if len(data) > MAX_AVATAR_BYTES:
        raise HTTPException(413, "Файл завеликий. Максимум 5 МіБ.")
    if not data:
        raise HTTPException(422, "Файл порожній.")
    try:
        with Image.open(BytesIO(data)) as source:
            if source.format not in ALLOWED_FORMATS:
                raise HTTPException(415, "Дозволені лише JPEG, PNG та WebP.")
            if source.width * source.height > MAX_AVATAR_PIXELS:
                raise HTTPException(413, "Зображення має забагато пікселів (максимум 16 Мп).")
            if getattr(source, "n_frames", 1) != 1:
                raise HTTPException(422, "Анімовані зображення не підтримуються.")
            source.verify()
        with Image.open(BytesIO(data)) as source:
            oriented = ImageOps.exif_transpose(source).convert("RGBA")
            # Keep the aspect ratio, crop the center, then flatten transparency.
            square = ImageOps.fit(oriented, (AVATAR_SIDE, AVATAR_SIDE), Image.Resampling.LANCZOS)
            clean = Image.new("RGB", square.size, "white")
            clean.paste(square, mask=square.getchannel("A"))
            # A fresh image contains no original EXIF, GPS, or other metadata.
            result = BytesIO()
            clean.save(result, format="JPEG", quality=85, optimize=True)
            return result.getvalue()
    except Image.DecompressionBombError:
        raise HTTPException(413, "Зображення має забагато пікселів.") from None
    except (UnidentifiedImageError, OSError, SyntaxError, ValueError, OverflowError):
        raise HTTPException(422, "Не вдалося прочитати зображення.") from None
