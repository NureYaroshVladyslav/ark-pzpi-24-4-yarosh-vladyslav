"""Authenticated OCR for product labels. No uploads or results are persisted."""

import os
import re
from statistics import median
from time import monotonic
from io import BytesIO
from typing import Annotated

from fastapi import APIRouter, File, HTTPException, Response, UploadFile
from PIL import Image, ImageFilter, ImageOps, ImageStat, UnidentifiedImageError
import pytesseract
from pydantic import BaseModel

from app.security import CurrentUser
from app.label_parser import parse_label_text
from app.schemas import LabelParseRequest, LabelProductDraft

# Avoid excessive OpenMP threading in the Tesseract subprocess.
# An explicitly configured environment value takes precedence.
os.environ.setdefault("OMP_THREAD_LIMIT", "1")

router = APIRouter(prefix="/api/ocr", tags=["OCR"])

MAX_BYTES = 10 * 1024 * 1024
MAX_PIXELS = 24_000_000

ALLOWED_FORMATS = {"JPEG", "PNG", "WEBP"}

OCR_LANGUAGES = "ukr+eng+rus+deu+fra"
OCR_MAX_SIDE = 2200
OCR_MAX_UPSCALE = 1.5
OCR_TIMEOUT_SECONDS = 20

OCR_MIN_CONFIDENCE = 60.0
OCR_STRONG_CONFIDENCE = 80.0
OCR_MIN_CONFIDENT_RATIO = 0.25


class LabelOcrRead(BaseModel):
    text: str
    languages: list[str]
    requires_review: bool = True


def prepare_label_image(image: Image.Image) -> Image.Image:
    """Improve small printed text while keeping image dimensions bounded."""

    scale = min(OCR_MAX_UPSCALE, OCR_MAX_SIDE / max(image.size))

    size = (
        max(1, round(image.width * scale)),
        max(1, round(image.height * scale)),
    )

    if size != image.size:
        image = image.resize(size, Image.Resampling.LANCZOS)

    background = Image.new("RGB", image.size, "white")
    background.paste(image, mask=image.getchannel("A"))

    prepared = ImageOps.autocontrast(
        ImageOps.grayscale(background)
    )

    return prepared.filter(
        ImageFilter.UnsharpMask(
            radius=1.5,
            percent=125,
            threshold=3,
        )
    )


# A second, bounded pass is used only for a clearly identified right-aligned
# single-column nutrition table. The generic OCR path remains available.
_NUMBER = re.compile(r"[0-9]{1,4}(?:[.,][0-9]{1,3})?")
_BASIS = re.compile(r"100\s*[gг](?:\s*[-–/]\s*[gгr])?", re.I)
_HEADING = re.compile(r"nutrition|nutrizionale|n[aä]hrwert|поживна\s+цінність|харчова\s+цінність|valeurs\s+nutrition", re.I)
_OTHER_BASIS = re.compile(r"\b(?:portion\w*|serving\w*|порці\w*|порци\w*)\b|100\s*(?:ml|мл)\b|\b\d+\s*%", re.I)
_ROW = {
    "energy": re.compile(r"^(?:energy|energ[yiаія]|energia|energie|énergie|energija|енергетична|калорії|calories)\b", re.I),
    "fat": re.compile(r"^(?:fat|fats|fett|grassi|gräsimi|masti|жири|жир|жиры|matières grasses)\b", re.I),
    "carbs": re.compile(r"^(?:carbohydrates?|carbs|carboidrati|kohlenhydrate|glucides?|hidratos|sacharidy|вуглеводи|углеводы)\b", re.I),
    "protein": re.compile(r"^(?:proteins?|proteine|proteinas|proteini|eiweiß|білки|белки|protéines?)\b", re.I),
    "other": re.compile(r"^(?:of which|dont|davon|з них|из них|saturates|sugars?|fibre|fiber|salt|sale|salz|sel|сіль|соль|w tym|varav|de las cuales|od tega|josta)\b", re.I),
}
_KCAL = re.compile(r"kcal|ккал", re.I)


def _words(data: dict) -> list[dict]:
    words = []
    for i, raw in enumerate(data["text"]):
        try:
            value = raw.strip()
            conf = float(data["conf"][i])
            x, y, w, h = (int(data[k][i]) for k in ("left", "top", "width", "height"))
        except (KeyError, IndexError, ValueError, TypeError):
            continue
        if value and conf >= 0 and w > 0 and h > 0:
            words.append(dict(text=value, conf=conf, x=x, y=y, w=w, h=h,
                              cx=x+w/2, cy=y+h/2,
                              line=tuple(data[k][i] for k in ("page_num", "block_num", "par_num", "line_num"))))
    return words


def _visual_lines(words: list[dict]) -> list[dict]:
    groups = {}
    for word in words:
        if word["conf"] >= OCR_MIN_CONFIDENCE and any(c.isalnum() for c in word["text"]):
            groups.setdefault(word["line"], []).append(word)
    lines = []
    for key, group in groups.items():
        group.sort(key=lambda w: w["x"])
        lines.append(dict(key=key, words=group, text=" ".join(w["text"] for w in group),
                          x=group[0]["x"], y=min(w["y"] for w in group),
                          cy=median(w["cy"] for w in group)))
    return sorted(lines, key=lambda line: (line["cy"], line["x"]))


def _row_kind(text: str) -> str | None:
    return next((key for key, pattern in _ROW.items() if pattern.search(text)), None)


def _recover_table(image: Image.Image, data: dict, deadline: float) -> str | None:
    """Normalize only clearly located single-column tables; never invent digits."""
    words = _words(data)
    if not words:
        return None
    h = max(5.0, median(w["h"] for w in words))
    lines = _visual_lines(words)
    width, height = image.size
    # Require an isolated 100 g column heading on the right, and a nearby
    # nutrition heading on the left. Do not guess a column in portion tables.
    headers = [w for w in words if w["conf"] >= OCR_MIN_CONFIDENCE
               and _BASIS.fullmatch(w["text"]) and w["x"] >= .68 * width]
    if len(headers) != 1:
        return None
    header = headers[0]
    nearby = [line for line in lines if header["cy"] - 10*h <= line["cy"] <= header["cy"] + 2*h]
    if not any(_HEADING.search(line["text"]) for line in nearby):
        return None
    if any(_OTHER_BASIS.search(line["text"]) for line in nearby):
        return None
    if any(w is not header and re.fullmatch(r"\d+", w["text"]) and w["cy"] > header["cy"]-h
           and w["cy"] < header["cy"]+h and w["x"] > width*.5 for w in words):
        return None
    left = max(0, int(header["x"] - .15*h))
    right = min(width, int(header["x"]+header["w"]+2*h))
    if right-left < 12:
        return None
    # Find row starts by actual text, not by the position of a digit in TSV order.
    anchors = []
    for line in lines:
        if line["cy"] <= header["cy"] + .35*h or line["x"] >= width*.45:
            continue
        kind = _row_kind(line["text"])
        if kind is None:
            continue
        if not anchors and kind != "energy":
            continue
        if anchors and line["cy"] - anchors[-1]["cy"] > 12*h:
            break
        if anchors and anchors[-1]["kind"] == kind:
            continue  # wrapped translations of the same row
        anchors.append(dict(kind=kind, cy=line["cy"]))
        if kind == "other" and re.match(r"^(?:salt|sale|salz|sel|сіль|соль)\b", line["text"], re.I) and any(a["kind"]=="protein" for a in anchors):
            break
    kinds = [a["kind"] for a in anchors if a["kind"] != "other"]
    if len(kinds) < 3 or len(kinds) != len(set(kinds)) or not anchors:
        return None
    # Only process rows ending at another recognized row. Bound the final row
    # using the remaining text rather than reading arbitrary package numbers.
    top = max(0, int(anchors[0]["cy"] - h))
    bottom = min(height, int(anchors[-1]["cy"] + 2.5*h))
    if bottom <= top:
        return None
    # Refuse a second visible value column: separate numeric tokens to the left
    # of the selected column, aligned with numeric tokens on its right.
    primary = [w for w in words if left <= w["cx"] <= right and top <= w["cy"] <= bottom]
    for w in words:
        if not (width*.6 <= w["cx"] < left and top <= w["cy"] <= bottom and _NUMBER.fullmatch(w["text"])):
            continue
        if any(_NUMBER.fullmatch(p["text"]) and abs(p["cy"]-w["cy"]) <= .6*h for p in primary):
            return None
    if any(_NUMBER.fullmatch(w["text"]) and (w["x"] < left or w["x"]+w["w"] > right)
           for w in primary):
        return None
    remaining = min(6.0, deadline-monotonic())
    if remaining < 1.0:
        return None
    crop = image.crop((left, top, right, bottom))
    # Read the original numeric pixels, not the text produced by the first pass.
    # A narrow crop excludes multilingual prose. Whitelist decimal punctuation.
    if ImageStat.Stat(crop).median[0] < 128:
        crop = ImageOps.invert(crop)
    crop = ImageOps.autocontrast(crop)
    scale = min(2.0, 2400/max(crop.size))
    pad = 12
    crop = crop.resize((max(1, round(crop.width*scale)), max(1, round(crop.height*scale))), Image.Resampling.LANCZOS)
    crop = ImageOps.expand(crop, border=pad, fill=255)
    try:
        numeric = pytesseract.image_to_data(crop, lang="eng", config="--psm 6 -c tessedit_char_whitelist=0123456789.,", output_type=pytesseract.Output.DICT, timeout=remaining)
    except (RuntimeError, pytesseract.TesseractError, pytesseract.TesseractNotFoundError):
        return None
    numbers = []
    for w in _words(numeric):
        if _NUMBER.fullmatch(w["text"]):
            numbers.append(dict(text=w["text"], conf=w["conf"], cy=top+(w["cy"]-pad)/scale))
    if not numbers:
        return None
    # Keep an explicit per-100-g basis and human-readable labels so the existing
    # parser understands the result without changes to the API or Android.
    canonical = ["Харчова цінність на 100 г"]
    names = {"energy": "Енергетична цінність", "fat": "Жири", "carbs": "Вуглеводи", "protein": "Білки"}
    for i, anchor in enumerate(anchors):
        kind = anchor["kind"]
        if kind not in names:
            continue
        lo = anchor["cy"] - .45*h
        hi = anchors[i+1]["cy"] - .45*h if i+1 < len(anchors) else bottom
        candidates = [n for n in numbers if lo <= n["cy"] < hi]
        if kind == "energy":
            units = [w for w in words if w["conf"] >= OCR_MIN_CONFIDENCE and _KCAL.search(w["text"]) and lo <= w["cy"] < hi and w["cx"] >= width*.6]
            candidates = [n for n in candidates if any(abs(n["cy"]-u["cy"]) <= .8*h for u in units)]
        if len(candidates) != 1 or candidates[0]["conf"] < 65:
            canonical.append(names[kind]+": [перевірте значення]")
            continue
        n = candidates[0]
        value = float(n["text"].replace(",", "."))
        old = [w for w in primary if _NUMBER.fullmatch(w["text"]) and w["conf"] >= OCR_MIN_CONFIDENCE and abs(w["cy"]-n["cy"]) <= .7*h]
        # A disagreement (including a lost comma) must not silently become a
        # numeric draft. If the first pass saw no number, the second may supply it.
        if any(float(w["text"].replace(",", ".")) != value for w in old) or not 0 <= value <= (900 if kind=="energy" else 100):
            canonical.append(names[kind]+": [перевірте значення]")
            continue
        canonical.append(f"{names[kind]}: {n['text']} {'ккал' if kind=='energy' else 'г'}")
    # Replace only this table, including its original potentially wrong values;
    # keep the other label text (ingredients, manufacturer, etc.).
    before, after = [], []
    for line in lines:
        if line["cy"] < header["cy"]-.6*h:
            before.append(line["text"])
        elif line["cy"] > bottom:
            after.append(line["text"])
    return "\n".join(before + canonical + after)


def extract_reliable_text(image: Image.Image) -> str:
    """Filter unreliable OCR results and preserve text lines."""

    deadline = monotonic() + OCR_TIMEOUT_SECONDS
    result = pytesseract.image_to_data(
        image,
        lang=OCR_LANGUAGES,
        config="--psm 11",
        output_type=pytesseract.Output.DICT,
        timeout=OCR_TIMEOUT_SECONDS,
    )

    lines = {}
    strong_words_by_line = {}

    total_words = 0
    confident_words = 0
    strong_words = 0

    for index, raw_word in enumerate(result["text"]):
        word = raw_word.strip()

        if not word:
            continue

        if not any(char.isalnum() for char in word):
            continue

        try:
            confidence = float(result["conf"][index])
        except (ValueError, TypeError):
            continue

        if confidence < 0:
            continue

        total_words += 1

        if confidence < OCR_MIN_CONFIDENCE:
            continue

        confident_words += 1

        line_key = (
            result["page_num"][index],
            result["block_num"][index],
            result["par_num"][index],
            result["line_num"][index],
        )

        lines.setdefault(line_key, []).append(word)

        letter_count = sum(
            char.isalpha() for char in word
        )

        if (
            confidence >= OCR_STRONG_CONFIDENCE
            and letter_count >= 3
        ):
            strong_words += 1

            strong_words_by_line[line_key] = (
                strong_words_by_line.get(line_key, 0) + 1
            )

    if total_words == 0:
        return ""

    confident_ratio = confident_words / total_words

    if confident_ratio < OCR_MIN_CONFIDENT_RATIO:
        return ""

    has_reliable_line = any(
        count >= 2
        for count in strong_words_by_line.values()
    )

    if not has_reliable_line and strong_words < 3:
        return ""

    original = "\n".join(" ".join(words) for words in lines.values()).strip()
    return _recover_table(image, result, deadline) or original


@router.post("/label", response_model=LabelOcrRead)
def recognize_label(
    user: CurrentUser,
    response: Response,
    file: Annotated[
        UploadFile,
        File(description="Фото етикетки: JPEG, PNG або WebP"),
    ],
):
    try:
        data = file.file.read(MAX_BYTES + 1)
    finally:
        file.file.close()

    if not data:
        raise HTTPException(
            status_code=422,
            detail="Файл порожній",
        )

    if len(data) > MAX_BYTES:
        raise HTTPException(
            status_code=413,
            detail="Розмір фото не може перевищувати 10 МБ",
        )

    try:
        with Image.open(BytesIO(data)) as source:

            if source.format not in ALLOWED_FORMATS:
                raise HTTPException(
                    status_code=415,
                    detail="Підтримуються JPEG, PNG та WebP",
                )

            if source.width * source.height > MAX_PIXELS:
                raise HTTPException(
                    status_code=413,
                    detail="Зображення має завелику роздільну здатність",
                )

            if getattr(source, "is_animated", False):
                raise HTTPException(
                    status_code=415,
                    detail="Завантажте одне статичне фото",
                )

            image = ImageOps.exif_transpose(source).convert("RGBA")

    except (
        Image.DecompressionBombError,
        Image.DecompressionBombWarning,
    ):
        raise HTTPException(
            status_code=413,
            detail="Зображення має завелику роздільну здатність",
        ) from None

    except (
        UnidentifiedImageError,
        OSError,
        ValueError,
        SyntaxError,
    ):
        raise HTTPException(
            status_code=422,
            detail="Не вдалося прочитати зображення",
        ) from None

    prepared = prepare_label_image(image)

    try:
        text = extract_reliable_text(prepared)

    except (
        pytesseract.TesseractNotFoundError,
        pytesseract.TesseractError,
    ):
        raise HTTPException(
            status_code=503,
            detail="Сервіс OCR недоступний",
        ) from None

    except RuntimeError:
        raise HTTPException(
            status_code=504,
            detail="Перевищено час розпізнавання",
        ) from None

    if not text:
        raise HTTPException(
            status_code=422,
            detail=(
                "Не вдалося надійно розпізнати текст. "
                "Спробуйте чіткіше фото етикетки"
            ),
        )

    response.headers["Cache-Control"] = "no-store"

    return LabelOcrRead(
        text=text,
        languages=OCR_LANGUAGES.split("+"),
        requires_review=True,
    )


@router.post("/parse", response_model=LabelProductDraft)
def parse_label(user: CurrentUser, payload: LabelParseRequest, response: Response):
    """Extract an editable draft from OCR text without saving a product."""
    response.headers["Cache-Control"] = "no-store"
    return parse_label_text(payload.text)
