import uuid
from collections.abc import Callable, Iterator

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import delete

from app.database import SessionLocal
from app.main import create_app
from app.models import VaultRecord


@pytest.fixture
def client() -> TestClient:
    with TestClient(create_app()) as test_client:
        yield test_client


@pytest.fixture
def cleanup_tokens() -> Iterator[list[uuid.UUID]]:
    """Tokens of vaults created by a test; their rows are deleted after the test"""
    tokens: list[uuid.UUID] = []
    yield tokens
    if tokens:
        with SessionLocal() as session:
            session.execute(delete(VaultRecord).where(VaultRecord.token.in_(tokens)))
            session.commit()


@pytest.fixture
def register_vault(client, cleanup_tokens) -> Callable[[], str]:
    """Registers a new vault via POST /api/vaults and returns its token"""

    def register() -> str:
        response = client.post("/api/vaults")
        assert response.status_code == 201
        token = response.json()["token"]
        cleanup_tokens.append(uuid.UUID(token))
        return token

    return register
