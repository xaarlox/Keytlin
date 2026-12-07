"""
Vault API end to end: HTTP request → route → repository → PostgreSQL → response.
Requires a running database (KEYTLIN_DATABASE_URL) with migrations applied
"""

import base64
import uuid
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier

from sqlalchemy import select

from app.database import SessionLocal
from app.models import VaultRecord


def b64(data: bytes) -> str:
    return base64.b64encode(data).decode("ascii")


BLOB_V1 = b"KTLN" + b"\x01" * 60
BLOB_V2 = b"KTLN" + b"\x02" * 120


# Registration and reading

def test_register_returns_new_token_with_version_zero(client, cleanup_tokens):
    response = client.post("/api/vaults")

    assert response.status_code == 201
    body = response.json()
    token = uuid.UUID(body["token"])
    cleanup_tokens.append(token)
    assert token.version == 4
    assert body["version"] == 0


def test_each_registration_gets_a_unique_token(register_vault):
    assert len({register_vault() for _ in range(5)}) == 5


def test_new_vault_has_no_blob_yet(client, register_vault):
    token = register_vault()

    response = client.get(f"/api/vaults/{token}")

    assert response.status_code == 200
    body = response.json()
    assert body["token"] == token
    assert body["blob"] is None
    assert body["version"] == 0
    assert body["updated_at"]


def test_unknown_token_returns_404(client):
    token = uuid.uuid4()

    get = client.get(f"/api/vaults/{token}")
    put = client.put(f"/api/vaults/{token}", json={"blob": b64(BLOB_V1), "base_version": 0})
    delete = client.delete(f"/api/vaults/{token}")

    for response in (get, put, delete):
        assert response.status_code == 404
        assert response.json() == {"detail": "Vault not found", "code": "vault_not_found"}


# Uploading (optimistic locking)

def test_first_upload_then_download_returns_same_bytes(client, register_vault):
    token = register_vault()

    put = client.put(f"/api/vaults/{token}", json={"blob": b64(BLOB_V1), "base_version": 0})
    assert put.status_code == 200
    assert put.json()["version"] == 1

    body = client.get(f"/api/vaults/{token}").json()
    assert base64.b64decode(body["blob"]) == BLOB_V1
    assert body["version"] == 1
    assert body["updated_at"] == put.json()["updated_at"]


def test_each_successful_update_increments_version_by_one(client, register_vault):
    token = register_vault()

    for base_version in range(3):
        response = client.put(
            f"/api/vaults/{token}", json={"blob": b64(BLOB_V1), "base_version": base_version}
        )
        assert response.status_code == 200
        assert response.json()["version"] == base_version + 1


def test_blob_size_is_stored(client, register_vault):
    token = register_vault()
    client.put(f"/api/vaults/{token}", json={"blob": b64(BLOB_V2), "base_version": 0})

    with SessionLocal() as session:
        record = session.scalars(select(VaultRecord).where(VaultRecord.token == uuid.UUID(token))).one()
    assert record.blob_size == len(BLOB_V2)
    assert record.encrypted_blob == BLOB_V2


def test_stale_base_version_returns_409_and_keeps_server_data(client, register_vault):
    token = register_vault()
    client.put(f"/api/vaults/{token}", json={"blob": b64(BLOB_V1), "base_version": 0})

    # Second device still thinks the version is 0
    response = client.put(f"/api/vaults/{token}", json={"blob": b64(BLOB_V2), "base_version": 0})

    assert response.status_code == 409
    assert response.json() == {
        "detail": "Vault was updated by another device",
        "code": "version_conflict",
        "current_version": 1,
    }
    body = client.get(f"/api/vaults/{token}").json()
    assert base64.b64decode(body["blob"]) == BLOB_V1
    assert body["version"] == 1


def test_base_version_ahead_of_server_is_also_a_conflict(client, register_vault):
    token = register_vault()

    response = client.put(f"/api/vaults/{token}", json={"blob": b64(BLOB_V1), "base_version": 5})

    assert response.status_code == 409
    assert response.json()["current_version"] == 0


def test_conflict_then_merge_and_retry_succeeds(client, register_vault):
    """The sync flow from the client's point of view: 409 → GET → merge → PUT with the new version"""
    token = register_vault()
    client.put(f"/api/vaults/{token}", json={"blob": b64(BLOB_V1), "base_version": 0})

    conflict = client.put(f"/api/vaults/{token}", json={"blob": b64(BLOB_V2), "base_version": 0})
    assert conflict.status_code == 409

    latest = client.get(f"/api/vaults/{token}").json()
    retry = client.put(
        f"/api/vaults/{token}", json={"blob": b64(BLOB_V2), "base_version": latest["version"]}
    )
    assert retry.status_code == 200
    assert retry.json()["version"] == 2


def test_concurrent_uploads_with_same_base_version_only_one_wins(client, register_vault):
    token = register_vault()
    attempts = 8
    barrier = Barrier(attempts)

    def upload(i: int) -> int:
        barrier.wait()  # all requests start at the same moment
        blob = b"KTLN" + bytes([i]) * 32
        return client.put(f"/api/vaults/{token}", json={"blob": b64(blob), "base_version": 0}).status_code

    with ThreadPoolExecutor(max_workers=attempts) as pool:
        statuses = list(pool.map(upload, range(attempts)))

    assert statuses.count(200) == 1
    assert statuses.count(409) == attempts - 1
    assert client.get(f"/api/vaults/{token}").json()["version"] == 1


# Deletion

def test_delete_removes_vault(client, register_vault):
    token = register_vault()
    client.put(f"/api/vaults/{token}", json={"blob": b64(BLOB_V1), "base_version": 0})

    response = client.delete(f"/api/vaults/{token}")

    assert response.status_code == 204
    assert response.content == b""
    assert client.get(f"/api/vaults/{token}").status_code == 404
    assert client.delete(f"/api/vaults/{token}").status_code == 404


def test_delete_does_not_affect_other_vaults(client, register_vault):
    kept, removed = register_vault(), register_vault()
    client.put(f"/api/vaults/{kept}", json={"blob": b64(BLOB_V1), "base_version": 0})

    client.delete(f"/api/vaults/{removed}")

    assert client.get(f"/api/vaults/{kept}").json()["version"] == 1
