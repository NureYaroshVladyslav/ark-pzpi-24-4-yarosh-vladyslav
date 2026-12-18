"""OCR endpoint tests. Run with: python -m pytest tests/test_ocr.py -v"""
from io import BytesIO
from random import Random

import pytest
from PIL import Image, ImageDraw, ImageFont

from app.api import ocr
from tests.helpers import client, raw_client


ENDPOINT = "/api/ocr/label"
EXPECTED_LANGUAGES = {"ukr", "eng", "rus", "deu", "fra"}


def image_bytes(image, image_format="PNG"):
    with BytesIO() as buffer:
        image.save(buffer, format=image_format)
        return buffer.getvalue()


def make_label(image_format="PNG"):
    image = Image.new("RGB", (1400, 900), "white")
    draw = ImageDraw.Draw(image)
    font = ImageFont.load_default(size=64)
    draw.multiline_text(
        (80, 100),
        "TEST PRODUCT LABEL\n"
        "Ingredients: apples and water\n"
        "Nutrition information\n"
        "Quality assurance test\n"
        "Manufacturer: QA Test Company",
        font=font,
        fill="black",
        spacing=30,
    )
    return image_bytes(image, image_format)


def upload(http_client, data, filename="label.png", mime_type="image/png"):
    return http_client.post(
        ENDPOINT, files={"file": (filename, data, mime_type)}
    )


@pytest.mark.parametrize(
    ("image_format", "filename", "mime_type"),
    [
        ("PNG", "label.png", "image/png"),
        ("JPEG", "label.jpg", "image/jpeg"),
        ("WEBP", "label.webp", "image/webp"),
    ],
)
def test_ocr_recognizes_label(client, image_format, filename, mime_type):
    response = upload(client, make_label(image_format), filename, mime_type)
    assert response.status_code == 200, response.text
    result = response.json()
    text = " ".join(result["text"].casefold().split())
    # Check recognizable words rather than exact whitespace and punctuation.
    assert "product" in text, result
    assert "ingredients" in text, result
    assert "apples" in text, result
    assert set(result["languages"]) == EXPECTED_LANGUAGES
    assert result["requires_review"] is True
    assert "no-store" in response.headers.get("cache-control", "").lower()


def test_ocr_requires_authentication(raw_client):
    response = upload(raw_client, make_label())
    assert response.status_code == 401, response.text


def test_ocr_rejects_missing_file(client):
    response = client.post(ENDPOINT)
    assert response.status_code == 422, response.text


def test_ocr_rejects_empty_file(client):
    response = upload(client, b"")
    assert response.status_code == 422, response.text
    assert "detail" in response.json()


def test_ocr_rejects_non_image(client):
    response = upload(client, b"This is not an image.", "test.txt", "text/plain")
    assert response.status_code == 422, response.text


def test_ocr_rejects_corrupted_image(client):
    response = upload(client, b"\x89PNG\r\n\x1a\ninvalid image data")
    assert response.status_code == 422, response.text


def test_ocr_rejects_unsupported_image_format(client):
    data = image_bytes(Image.new("RGB", (300, 300), "white"), "BMP")
    response = upload(client, data, "label.bmp", "image/bmp")
    assert response.status_code == 415, response.text


def test_ocr_rejects_file_over_10_mb(client):
    response = upload(client, b"x" * (10 * 1024 * 1024 + 1))
    assert response.status_code == 413, response.text


def test_ocr_rejects_excessive_pixel_count(client, monkeypatch):
    # Use a small test limit to avoid allocating a 24-million-pixel image.
    monkeypatch.setattr(ocr, "MAX_PIXELS", 10_000)
    data = image_bytes(Image.new("RGB", (101, 100), "white"))
    response = upload(client, data)
    assert response.status_code == 413, response.text


def test_ocr_rejects_blank_image(client):
    data = image_bytes(Image.new("RGB", (1000, 800), "white"))
    response = upload(client, data)
    assert response.status_code == 422, response.text
    assert "detail" in response.json()


def test_ocr_rejects_noise_without_text(client):
    # Reproducible low-contrast noise, without any printed characters.
    rng = Random(42)
    size = (640, 480)
    pixels = bytes(rng.randint(115, 140) for _ in range(size[0] * size[1]))
    image = Image.frombytes("L", size, pixels)
    response = upload(client, image_bytes(image))
    assert response.status_code == 422, response.text


def test_ocr_does_not_create_catalog_products(client):
    before = client.get("/api/products")
    assert before.status_code == 200, before.text
    response = upload(client, make_label())
    assert response.status_code == 200, response.text
    after = client.get("/api/products")
    assert after.status_code == 200, after.text
    assert after.json() == before.json()
