import pytest

from app.label_parser import parse_label_text
from tests.helpers import client, raw_client

ENDPOINT = "/api/ocr/parse"


@pytest.mark.parametrize("text", [
    "Харчова цінність на 100 г\nЕнергетична цінність: 552 кДж / 133 ккал\nБілки: 7 г\nЖири: 9,1 г\nВуглеводи: 4,9 г",
    "Nutrition information per 100 g\nEnergy: 552 kJ / 133 kcal\nProtein: 7 g\nFat: 9.1 g\nCarbohydrates: 4.9 g",
    "Nährwertangaben pro 100 g\nEnergie 552 kJ / 133 kcal\nEiweiß 7 g\nFett 9,1 g\nKohlenhydrate 4,9 g",
    "Valeurs nutritionnelles pour 100 g\nÉnergie 552 kJ / 133 kcal\nProtéines 7 g\nMatières grasses 9,1 g\nGlucides 4,9 g",
])
def test_transcribe_label(text):
    draft = parse_label_text(text)
    assert (draft.calories_per_100g, draft.protein_per_100g, draft.fat_per_100g, draft.carbs_per_100g) == (133, 7, 9.1, 4.9)
    assert draft.requires_review is True


@pytest.mark.parametrize("text", [
    "Protein: 7 g", "Nutrition per serving\nProtein: 7 g",
    "Nutrition per 100 ml\nProtein: 7 g",
    "100 g / portion 30 g\nProtein: 7 g 2.1 g",
    "Nutrition per 100 g\nProtein: 7 g 2.1 g",
    "Nutrition per 100 g\nProtein: -7 g",
    "Nutrition per 100 g\nProtein: 101 g",
    "Nutrition per 100 g\nProtein: 7 g\nProtein: 8 g",
    "Nutrition per 100 g\nIngredients: milk\nProtein: 7 g",
    "Nutrition per 100 g\nOf which saturates: 5 g",
])
def test_ambiguous_or_invalid_values_stay_empty(text):
    assert parse_label_text(text).protein_per_100g is None


def test_explicit_metadata_and_row_basis():
    draft = parse_label_text("Назва продукту: QA Product\nБренд: QA Test\nШтрихкод: 5901234123457\nБілки: 0 г на 100 г")
    assert draft.name == "QA Product"
    assert draft.brand == "QA Test"
    assert draft.barcode == "5901234123457"
    assert draft.protein_per_100g == 0
    assert draft.fat_per_100g is None


def test_unrelated_text_and_bad_barcode():
    draft = parse_label_text("Виробник: QA Test\nШтрихкод: 5901234123458\nМаса нетто 500 г")
    assert draft.name is None and draft.brand is None and draft.barcode is None
    assert draft.calories_per_100g is None


def test_parse_requires_authentication(raw_client):
    assert raw_client.post(ENDPOINT, json={"text": "QA label"}).status_code == 401


@pytest.mark.parametrize("text", ["", "  ", "a" * 20001])
def test_invalid_request(client, text):
    assert client.post(ENDPOINT, json={"text": text}).status_code == 422


def test_parse_does_not_create_product(client):
    before = client.get("/api/products").json()
    response = client.post(ENDPOINT, json={"text": "Назва: QA Parser\nБілки: 7 г на 100 г"})
    assert response.status_code == 200, response.text
    assert response.json()["protein_per_100g"] == 7
    assert response.json()["requires_review"] is True
    assert response.headers["cache-control"] == "no-store"
    assert client.get("/api/products").json() == before


# Regression: wrapped multilingual rows as returned by real label OCR.
REAL_TABLE = """Nutrition dedaration Dichiarazione nutrizionale Nahrwertdeklaration
Поживна цінність
100g-r
Energy Energia Energie Energie
1521
Energia Valoare energetica Energija
Energia Енергийна стойност Енергетична цінність Energji
Ксаї-ккал
359
Fat Grassi Fett Matières grasses
Gräsimi Masti Masti Mascobe Tuky Жири Yndyra
2,0
SE
of which saturates
9-г
0,5
Carbohydrate Carboidrati Kohlenhydrate Glucides
Hidratos de carbono Glucide
Sacharidy Вуглеводи Karbohidrate
g-F
71
of which sugars
3,5
Fibre Fibre Ballaststoffe
3,0
Protein Proteine Eiweiß Protéines
Proteine Bjelancevine Білки Proteine
gt
13
Salt Sale Salz Sel
9-г
0,01"""


def test_wrapped_multilingual_table():
    result = parse_label_text(REAL_TABLE)
    assert (result.calories_per_100g, result.protein_per_100g,
            result.fat_per_100g, result.carbs_per_100g) == (359, 13, 2, 71)
    assert result.name is None and result.brand is None and result.barcode is None
    assert result.requires_review is True


def test_wrapped_multilingual_table_endpoint(client):
    response = client.post(ENDPOINT, json={"text": REAL_TABLE})
    assert response.status_code == 200
    draft = response.json()
    assert (draft['calories_per_100g'], draft['protein_per_100g'],
            draft['fat_per_100g'], draft['carbs_per_100g']) == (359, 13, 2, 71)
    assert draft['requires_review'] is True


@pytest.mark.parametrize('text', [
    'Nutrition per 100 g\nProtein\n7 g\n2.1 g',
    'Nutrition per 100 g\nProtein\n7\n2.1',
    'Nutrition per 100 g\nProtein\n-7 g',
    'Nutrition per 100 g\nProtein\n101 g',
    'Nutrition per 100 g\nProtein\nIngredients: milk\n7 g',
    'Nutrition per serving\nProtein\n7 g',
    'Nutrition per 100 ml\nProtein\n7 g',
    'Nutrition per 100 g / portion 30 g\nProtein\n7 g',
    'Маса нетто\n100g-r\nProtein\n7',
    'Nutrition per 100 g\nProtein\n7 g\nProtein\n8 g',
    'Nutrition per 100 g\nProtein\n7 mg',
])
def test_wrapped_ambiguous_values_stay_empty(text):
    assert parse_label_text(text).protein_per_100g is None


def test_wrapped_single_units_and_subrows():
    draft = parse_label_text('Nutrition per 100 g\nEnergy\n552 kJ\n133 kcal\nFat\n9,1 g\nOf which saturates\n5,9 g\nCarbohydrates\n4,9 g\nOf which sugars\n4,5 g\nProtein\n7 g')
    assert (draft.calories_per_100g, draft.protein_per_100g,
            draft.fat_per_100g, draft.carbs_per_100g) == (133, 7, 9.1, 4.9)


def test_kj_only_is_not_kcal():
    assert parse_label_text('Nutrition per 100 g\nEnergy\n552 kJ').calories_per_100g is None


def test_multilingual_inline_rows():
    draft = parse_label_text('Nutrition per 100 g\nEnergy Energia 359 kcal\nFat Fett Жири 2 g\nCarbohydrate Glucides Вуглеводи 71 g\nProtein Proteine Білки 13 g')
    assert (draft.calories_per_100g, draft.protein_per_100g,
            draft.fat_per_100g, draft.carbs_per_100g) == (359, 13, 2, 71)


def test_split_portion_header_does_not_reenable_bare_table():
    draft = parse_label_text('Nutrition information per serving\n100g-r\nProtein\n7')
    assert draft.protein_per_100g is None


def test_parse_then_explicit_catalog_save(client):
    before = client.get('/api/products').json()
    response = client.post(ENDPOINT, json={'text': REAL_TABLE})
    assert response.status_code == 200
    draft = response.json()
    assert client.get('/api/products').json() == before
    # Simulate the reviewed form: user fills the missing name and brand.
    payload = {key: value for key, value in draft.items() if key != 'requires_review'}
    payload.update(name='QA OCR Table', brand='QA Test', barcode='5901234123457')
    created = client.post('/api/products', json=payload)
    assert created.status_code == 201, created.text
    product = created.json()
    lookup = client.get('/api/products/barcode/5901234123457')
    assert lookup.status_code == 200 and lookup.json()['id'] == product['id']
    assert lookup.json()['calories_per_100g'] == 359
    assert client.post('/api/products', json=payload).status_code == 409
    assert client.delete('/api/products/' + product['id']).status_code == 204
    assert client.get('/api/products').json() == before
