"""
VaultRepository against a real PostgreSQL: transactions and row locking.
These cases cannot be reproduced reliably through HTTP, so the sessions
are controlled directly
"""

import threading
import uuid

import pytest
from sqlalchemy import update

from app.database import SessionLocal
from app.errors import VaultNotFoundError, VersionConflictError
from app.models import VaultRecord
from app.repository import VaultRepository


@pytest.fixture
def token(cleanup_tokens) -> uuid.UUID:
    with SessionLocal() as session:
        record = VaultRepository(session).create()
    cleanup_tokens.append(record.token)
    return record.token


def test_create_commits_record(token):
    # A new session sees the record: create() has committed
    with SessionLocal() as session:
        record = VaultRepository(session).get(token)
    assert record.version == 0
    assert record.encrypted_blob is None
    assert record.blob_size == 0
    assert record.created_at is not None


def test_update_commits_new_version(token):
    with SessionLocal() as session:
        returned = VaultRepository(session).update(token, b"KTLN-1", base_version=0)

    with SessionLocal() as session:
        stored = VaultRepository(session).get(token)
    assert returned.version == stored.version == 1
    assert stored.encrypted_blob == b"KTLN-1"
    assert stored.updated_at >= stored.created_at


def test_failed_update_leaves_session_usable(token):
    with SessionLocal() as session:
        repository = VaultRepository(session)
        with pytest.raises(VersionConflictError) as error:
            repository.update(token, b"KTLN", base_version=3)
        assert error.value.current_version == 0

        # Rolled back cleanly: the same session can continue
        assert repository.update(token, b"KTLN", base_version=0).version == 1


def test_missing_token_raises_not_found():
    missing = uuid.uuid4()
    with SessionLocal() as session:
        repository = VaultRepository(session)
        with pytest.raises(VaultNotFoundError):
            repository.get(missing)
        with pytest.raises(VaultNotFoundError):
            repository.update(missing, b"KTLN", base_version=0)
        with pytest.raises(VaultNotFoundError):
            repository.delete(missing)


def test_concurrent_update_waits_for_lock_and_then_conflicts(token):
    """
    Deterministic race: transaction A has updated the row but not committed yet.
    Transaction B with the same base_version must block on the row lock and,
    after A commits, see the new version and get a conflict (not overwrite A)
    """
    session_a = SessionLocal()
    session_a.execute(
        update(VaultRecord)
        .where(VaultRecord.token == token, VaultRecord.version == 0)
        .values(encrypted_blob=b"from-A", blob_size=6, version=VaultRecord.version + 1)
    )

    outcome: dict[str, object] = {}

    def device_b() -> None:
        with SessionLocal() as session_b:
            try:
                VaultRepository(session_b).update(token, b"from-B", base_version=0)
                outcome["result"] = "written"
            except VersionConflictError as exc:
                outcome["result"] = exc

    thread = threading.Thread(target=device_b)
    thread.start()
    thread.join(timeout=0.5)
    assert thread.is_alive(), "B must wait while A holds the row lock"

    session_a.commit()
    session_a.close()
    thread.join(timeout=5)

    assert isinstance(outcome["result"], VersionConflictError)
    assert outcome["result"].current_version == 1
    with SessionLocal() as session:
        assert VaultRepository(session).get(token).encrypted_blob == b"from-A"


def test_delete_commits(token):
    with SessionLocal() as session:
        VaultRepository(session).delete(token)

    with SessionLocal() as session, pytest.raises(VaultNotFoundError):
        VaultRepository(session).get(token)
