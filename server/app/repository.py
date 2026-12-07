"""
Data access layer: all SQL operations on the vault_records table

Routes never use SQLAlchemy directly — only through this class.
This keeps HTTP logic and database logic separate and independently testable

Transactions: each write method is a single SQL statement followed by an explicit
commit, so a successful return means the data is already on disk.
If a method raises, nothing is committed; the request session rolls back on close
"""
import uuid

from sqlalchemy import insert, update, func, select, delete
from sqlalchemy.orm import Session

from app.errors import VaultNotFoundError, VersionConflictError
from app.models import VaultRecord


class VaultRepository:
    def __init__(self, session: Session) -> None:
        self._session = session

    def create(self) -> VaultRecord:
        """
        Creates an empty record (blob = NULL, version = 0) with a new random token

        Implementation: INSERT INTO vault_records (token) VALUES (:token) RETURNING ...
        The token (UUIDv4) is generated here, the other columns get their defaults
        """
        stmt = insert(VaultRecord).values(token=uuid.uuid4()).returning(VaultRecord)
        record = self._session.scalars(stmt).one()
        self._session.commit()
        return record

    def get(self, token: uuid.UUID) -> VaultRecord:
        """
        Returns the record for the token

        :raises VaultNotFoundError: if there is no such record
        """
        record = self._session.get(VaultRecord, token)
        if record is None:
            raise VaultNotFoundError
        return record

    def update(self, token: uuid.UUID, blob: bytes, base_version: int) -> VaultRecord:
        """
        Atomically writes a new vault version (optimistic locking):

            UPDATE vault_records
            SET encrypted_blob = :blob, blob_size = :size,
                version = version + 1, updated_at = now()
            WHERE token = :token AND version = :base_version
            RETURNING *;

        The version check and the write are one statement, so of two concurrent
        requests with the same base_version exactly one succeeds: PostgreSQL locks
        the row, and the second UPDATE re-evaluates WHERE against the new version
        and matches 0 rows

        :raises VaultNotFoundError: if there is no such record.
        :raises VersionConflictError: if the server version != base_version
        """
        stmt = (
            update(VaultRecord)
            .where(VaultRecord.token == token, VaultRecord.version == base_version)
            .values(
                encrypted_blob=blob,
                blob_size=len(blob),
                version=VaultRecord.version + 1,
                updated_at=func.now(),
            )
            .returning(VaultRecord)
            .execution_options(populate_existing=True)
        )
        record = self._session.scalars(stmt).one_or_none()

        if record is None:
            # Nothing was written. The extra SELECT only chooses the error (404 or 409);
            # it does not affect the correctness of the write
            current_version = self._session.scalar(
                select(VaultRecord.version).where(VaultRecord.token == token)
            )
            self._session.rollback()
            if current_version is None:
                raise VaultNotFoundError
            raise VersionConflictError(current_version=current_version)

        self._session.commit()
        return record

    def delete(self, token: uuid.UUID) -> None:
        """
        Deletes the record together with its blob

        Implementation: DELETE FROM vault_records WHERE token = :token RETURNING token

        :raises VaultNotFoundError: if there is no such record
        """
        stmt = delete(VaultRecord).where(VaultRecord.token == token).returning(VaultRecord.token)
        deleted = self._session.scalar(stmt)
        if deleted is None:
            self._session.rollback()
            raise VaultNotFoundError
        self._session.commit()
