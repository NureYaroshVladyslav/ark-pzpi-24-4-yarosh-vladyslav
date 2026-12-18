"""Private avatar API regression tests; use the project's isolated DB fixtures."""
from io import BytesIO

from PIL import Image
from sqlalchemy import create_engine, inspect

from app.avatar_image import MAX_AVATAR_BYTES, normalize_avatar
from app.db import Base
from app.models import UserAvatar
from tests.helpers import login_account

PATH = '/api/auth/me/avatar'


def image_bytes(color='red', fmt='PNG', size=(640, 480), **save_options):
    stream = BytesIO()
    Image.new('RGB', size, color).save(stream, format=fmt, **save_options)
    return stream.getvalue()


def upload(client, data, headers=None, name='avatar.png', mime='image/png'):
    return client.put(PATH, files={'file': (name, data, mime)}, headers=headers)


def test_avatar_lifecycle(client):
    initial = client.get('/api/auth/me').json()
    assert initial['avatar_url'] is None and initial['avatar_version'] is None
    assert client.get(PATH).status_code == 404
    first = upload(client, image_bytes())
    assert first.status_code == 200, first.text
    assert first.json()['avatar_url'] == PATH
    version = first.json()['avatar_version']
    assert version and first.json()['id'] == initial['id']
    assert client.get('/api/auth/me').json()['avatar_version'] == version
    photo = client.get(PATH)
    assert photo.status_code == 200 and photo.headers['content-type'] == 'image/jpeg'
    assert 'no-store' in photo.headers['cache-control']
    with Image.open(BytesIO(photo.content)) as result:
        assert result.size == (512, 512) and result.format == 'JPEG'
    second = upload(client, image_bytes('blue'))
    assert second.status_code == 200 and second.json()['avatar_version'] != version
    assert client.get(PATH).content != photo.content
    assert client.delete(PATH).status_code == 204
    assert client.delete(PATH).status_code == 204
    assert client.get(PATH).status_code == 404
    assert client.get('/api/auth/me').json()['avatar_version'] is None


def test_avatar_isolation(raw_client):
    a = login_account(raw_client, 'avatar-a@example.com')
    b = login_account(raw_client, 'avatar-b@example.com')
    assert upload(raw_client, image_bytes('red'), a).status_code == 200
    original = raw_client.get(PATH, headers=a).content
    assert raw_client.get(PATH, headers=b).status_code == 404
    assert raw_client.get('/api/auth/me', headers=b).json()['avatar_url'] is None
    assert upload(raw_client, image_bytes('blue'), b).status_code == 200
    assert raw_client.get(PATH, headers=b).content != original
    assert raw_client.delete(PATH, headers=b).status_code == 204
    assert raw_client.get(PATH, headers=a).content == original


def test_avatar_requires_auth(raw_client):
    assert raw_client.get(PATH).status_code == 401
    assert upload(raw_client, image_bytes()).status_code == 401
    assert raw_client.delete(PATH).status_code == 401


def test_bad_upload_keeps_previous_avatar(client):
    assert upload(client, image_bytes()).status_code == 200
    original = client.get(PATH).content
    version = client.get('/api/auth/me').json()['avatar_version']
    for data, code in [(b'', 422), (b'not an image', 422),
                       (image_bytes(fmt='GIF'), 415),
                       (b'x' * (MAX_AVATAR_BYTES + 1), 413),
                       (image_bytes(size=(4001, 4000)), 413)]:
        assert upload(client, data).status_code == code
        assert client.get(PATH).content == original
        assert client.get('/api/auth/me').json()['avatar_version'] == version


def test_avatar_strips_metadata_and_accepts_jpeg_webp():
    exif = Image.Exif()
    exif[270] = 'private test metadata'
    for fmt in ('JPEG', 'WEBP'):
        source = image_bytes(fmt=fmt, exif=exif)
        with Image.open(BytesIO(normalize_avatar(source))) as result:
            assert result.format == 'JPEG' and result.size == (512, 512)
            assert not result.getexif()


def test_avatar_table_created_without_replacing_users(tmp_path):
    engine = create_engine(f'sqlite:///{tmp_path / "avatar-migration.db"}')
    try:
        Base.metadata.create_all(engine, tables=[t for t in Base.metadata.sorted_tables if t is not UserAvatar.__table__])
        with engine.begin() as conn:
            conn.exec_driver_sql("INSERT INTO users (id,email,name,password_hash,created_at) VALUES ('old','old@example.com','Old','hash','2026-12-01')")
        Base.metadata.create_all(engine)
        Base.metadata.create_all(engine)
        assert 'user_avatars' in inspect(engine).get_table_names()
        with engine.connect() as conn:
            assert conn.exec_driver_sql('SELECT id FROM users').scalar_one() == 'old'
            assert conn.exec_driver_sql('SELECT count(*) FROM user_avatars').scalar_one() == 0
    finally:
        engine.dispose()
