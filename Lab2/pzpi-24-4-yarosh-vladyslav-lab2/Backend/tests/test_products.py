"""Run with: python -m pytest -q"""



from tests.helpers import client


def sample_product():
    return {
        "name": "Яблуко",
        "brand": None,
        "calories_per_100g": 52,
        "protein_per_100g": 0.3,
        "fat_per_100g": 0.2,
        "carbs_per_100g": 13.8,
    }


def test_health(client):
    response = client.get("/health")
    assert response.status_code == 200
    assert response.json()["status"] == "ok"


def test_product_crud(client):
    assert client.get("/api/products").json() == []
    added = client.post("/api/products", json=sample_product())
    assert added.status_code == 201
    product_id = added.json()["id"]
    assert added.json()["name"] == "Яблуко"
    assert len(client.get("/api/products").json()) == 1
    updated = client.patch(f"/api/products/{product_id}", json={"name": "Груша"})
    assert updated.status_code == 200
    assert updated.json()["name"] == "Груша"
    assert client.get(f"/api/products/{product_id}").json()["name"] == "Груша"
    assert client.delete(f"/api/products/{product_id}").status_code == 204
    assert client.get(f"/api/products/{product_id}").status_code == 404


def test_rejects_invalid_product(client):
    data = sample_product()
    data["calories_per_100g"] = -10
    assert client.post("/api/products", json=data).status_code == 422
    data = sample_product()
    data["name"] = "   "
    assert client.post("/api/products", json=data).status_code == 422


def test_update_required_field_cannot_be_null(client):
    created = client.post("/api/products", json=sample_product()).json()
    response = client.patch(
        f"/api/products/{created['id']}", json={"calories_per_100g": None}
    )
    assert response.status_code == 422
