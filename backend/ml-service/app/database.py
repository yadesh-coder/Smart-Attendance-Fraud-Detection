from contextlib import contextmanager
from contextvars import ContextVar
from pathlib import Path
from threading import Lock, Thread
from typing import Optional
import logging
import random
import time
import mysql.connector
from mysql.connector import errors as mysql_errors
from mysql.connector import pooling
from app.config import settings


logger = logging.getLogger("ml-service.database")

_SYSTEM_CA_CANDIDATES = (
    "/etc/ssl/certs/ca-certificates.crt",
    "/etc/pki/tls/certs/ca-bundle.crt",
)

# MySQL/TiDB error codes indicating a stale, dropped, or temporarily lost connection.
_TRANSIENT_DISCONNECT_CODES = {2006, 2013, 2055, 4031, 1053, 1927}

_POOL_LOCK = Lock()
_POOLS: dict[tuple, pooling.MySQLConnectionPool] = {}
_SCOPED_CONN: ContextVar[Optional[object]] = ContextVar("ml_scoped_db_conn", default=None)

_STATE_LOCK = Lock()
_READINESS_CACHE: dict[str, object] = {
    "ready": False,
    "status": "INITIALIZING",
    "last_check_ts": 0.0,
    "last_error": None,
    "warmed_connections": 0,
}
_WARMUP_THREAD: Optional[Thread] = None


class DatabaseUnavailableError(RuntimeError):
    """Raised when the database cannot be reached after bounded retries."""


class DatabasePoolExhaustedError(DatabaseUnavailableError):
    """Raised when the bounded connection pool has no free connections after retries."""


def resolve_db_name(db_name: Optional[str] = None) -> str:
    raw = db_name or settings.MYSQL_DATABASE
    prefix = settings.MYSQL_DB_PREFIX
    if prefix and not raw.startswith(prefix):
        return f"{prefix}{raw}"
    return raw


def _build_connect_kwargs(target_db: str) -> dict:
    connect_kwargs = {
        "host": settings.MYSQL_HOST,
        "port": settings.MYSQL_PORT,
        "user": settings.MYSQL_USER,
        "password": settings.MYSQL_PASSWORD,
        "database": target_db,
        "connection_timeout": settings.MYSQL_CONNECT_TIMEOUT,
    }

    if settings.MYSQL_SSL_ENABLED:
        if settings.MYSQL_SSL_CA:
            ca_path = Path(settings.MYSQL_SSL_CA)
            if not ca_path.is_file():
                raise FileNotFoundError(f"Configured MYSQL_SSL_CA file not found: {ca_path}")
            connect_kwargs["ssl_ca"] = str(ca_path)
        elif settings.MYSQL_SSL_VERIFY_CERT:
            for candidate in _SYSTEM_CA_CANDIDATES:
                if Path(candidate).is_file():
                    connect_kwargs["ssl_ca"] = candidate
                    break
            else:
                raise ValueError(
                    "MYSQL_SSL_CA must be set when TLS certificate verification is enabled"
                )
        connect_kwargs["ssl_verify_cert"] = settings.MYSQL_SSL_VERIFY_CERT
        connect_kwargs["ssl_verify_identity"] = settings.MYSQL_SSL_VERIFY_IDENTITY

    return connect_kwargs


def _pool_key(target_db: str) -> tuple:
    return (
        settings.MYSQL_HOST,
        settings.MYSQL_PORT,
        settings.MYSQL_USER,
        settings.MYSQL_DB_PREFIX,
        target_db,
        settings.MYSQL_SSL_ENABLED,
        settings.MYSQL_SSL_CA,
        settings.MYSQL_POOL_SIZE,
    )


def _backoff_sleep(attempt: int) -> None:
    base_sec = max(0.01, settings.MYSQL_POOL_BACKOFF_BASE_MS / 1000.0)
    delay = base_sec * (2 ** attempt)
    jitter = random.uniform(0.0, base_sec * 0.5)
    time.sleep(min(delay + jitter, 2.5))


def _is_transient_disconnect(exc: Exception) -> bool:
    if isinstance(exc, mysql_errors.InterfaceError):
        return True
    if isinstance(exc, (mysql_errors.OperationalError, mysql_errors.DatabaseError)):
        errno = getattr(exc, "errno", None)
        if errno in _TRANSIENT_DISCONNECT_CODES:
            return True
    return False


def _set_readiness_state(ready: bool, status: str, error: Optional[str] = None, warmed: Optional[int] = None) -> None:
    with _STATE_LOCK:
        _READINESS_CACHE["ready"] = ready
        _READINESS_CACHE["status"] = status
        _READINESS_CACHE["last_check_ts"] = time.monotonic()
        _READINESS_CACHE["last_error"] = error
        if warmed is not None:
            _READINESS_CACHE["warmed_connections"] = warmed


def _get_pool(target_db: str) -> pooling.MySQLConnectionPool:
    key = _pool_key(target_db)
    with _POOL_LOCK:
        pool = _POOLS.get(key)
        if pool is None:
            pool_name = f"ml_pool_{abs(hash(key)) % 1000000}"
            kwargs = _build_connect_kwargs(target_db)
            pool = pooling.MySQLConnectionPool(
                pool_name=pool_name,
                pool_size=max(1, settings.MYSQL_POOL_SIZE),
                pool_reset_session=True,
                **kwargs,
            )
            _POOLS[key] = pool
        return pool


def _invalidate_pool(target_db: str) -> None:
    key = _pool_key(target_db)
    with _POOL_LOCK:
        _POOLS.pop(key, None)


def _safe_close_conn(conn) -> None:
    if conn is None:
        return
    try:
        conn.close()
    except Exception:
        pass


def get_connection(db_name: Optional[str] = None):
    """
    Borrow a connection from the bounded pool using retries with exponential backoff and jitter.
    Never falls back to creating unbounded unpooled connections.
    """
    target_db = resolve_db_name(db_name)
    max_retries = max(0, settings.MYSQL_POOL_ACQUIRE_RETRIES)
    last_exc: Optional[Exception] = None

    for attempt in range(max_retries + 1):
        try:
            pool = _get_pool(target_db)
            conn = pool.get_connection()
            if not conn.is_connected():
                try:
                    conn.reconnect(attempts=1, delay=0)
                except Exception as rec_exc:
                    _safe_close_conn(conn)
                    raise rec_exc
            _set_readiness_state(True, "READY", None)
            return conn
        except mysql_errors.PoolError as pool_exc:
            last_exc = pool_exc
            logger.warning("ML DB pool exhausted for %s (attempt %d/%d)", target_db, attempt + 1, max_retries + 1)
            if attempt < max_retries:
                _backoff_sleep(attempt)
            else:
                raise DatabasePoolExhaustedError(f"Database connection pool exhausted for {target_db}") from pool_exc
        except Exception as exc:
            last_exc = exc
            if _is_transient_disconnect(exc):
                _invalidate_pool(target_db)
            _set_readiness_state(False, "UNAVAILABLE", type(exc).__name__)
            logger.warning(
                "ML DB connection attempt %d/%d failed for %s: %s",
                attempt + 1,
                max_retries + 1,
                target_db,
                type(exc).__name__,
            )
            if attempt < max_retries:
                _backoff_sleep(attempt)

    raise DatabaseUnavailableError(
        f"Database unavailable for {target_db} after {max_retries + 1} attempts: {type(last_exc).__name__}"
    ) from last_exc


def warmup_pool(db_name: Optional[str] = None, max_attempts: Optional[int] = None) -> bool:
    """
    Controlled startup warm-up for at most min(MYSQL_WARMUP_CONNECTIONS, MYSQL_POOL_SIZE)
    connections with bounded retries, backoff, and jitter.
    """
    target_db = resolve_db_name(db_name)
    desired = max(1, min(settings.MYSQL_WARMUP_CONNECTIONS, settings.MYSQL_POOL_SIZE))
    attempts = max(1, max_attempts if max_attempts is not None else settings.MYSQL_WARMUP_RETRY_ATTEMPTS)

    for attempt in range(attempts):
        held = []
        try:
            for _ in range(desired):
                conn = get_connection(target_db)
                cur = conn.cursor()
                try:
                    cur.execute("SELECT 1")
                    cur.fetchone()
                finally:
                    cur.close()
                held.append(conn)
            _set_readiness_state(True, "READY", None, warmed=len(held))
            logger.info("ML DB pool warmed (%d connection(s)) for %s", len(held), target_db)
            return True
        except Exception as exc:
            _set_readiness_state(False, "UNAVAILABLE", type(exc).__name__, warmed=0)
            logger.warning(
                "ML DB warm-up attempt %d/%d failed for %s: %s",
                attempt + 1,
                attempts,
                target_db,
                type(exc).__name__,
            )
            if attempt + 1 < attempts:
                _backoff_sleep(attempt)
        finally:
            for conn in held:
                _safe_close_conn(conn)
    return False


def start_background_warmup(db_name: Optional[str] = None) -> None:
    """Launch warm-up in a daemon thread so startup never deadlocks if TiDB is briefly unavailable."""
    global _WARMUP_THREAD
    if not settings.MYSQL_WARMUP_ENABLED:
        return
    with _STATE_LOCK:
        if _WARMUP_THREAD is not None and _WARMUP_THREAD.is_alive():
            return
        _WARMUP_THREAD = Thread(
            target=warmup_pool,
            kwargs={"db_name": db_name},
            name="ml-db-warmup",
            daemon=True,
        )
        _WARMUP_THREAD.start()


def check_database_readiness(db_name: Optional[str] = None, force: bool = False) -> dict:
    """Verify database readiness with a short TTL cache to avoid overloading TiDB on health polls."""
    now = time.monotonic()
    ttl = settings.MYSQL_READINESS_CACHE_SECONDS
    with _STATE_LOCK:
        last_ts = float(_READINESS_CACHE["last_check_ts"])
        if not force and last_ts > 0 and (now - last_ts) < ttl:
            return {
                "ready": bool(_READINESS_CACHE["ready"]),
                "status": str(_READINESS_CACHE["status"]),
                "pool_size": settings.MYSQL_POOL_SIZE,
                "warmed_connections": int(_READINESS_CACHE["warmed_connections"]),
            }

    target_db = resolve_db_name(db_name)
    conn = None
    try:
        conn = get_connection(target_db)
        cur = conn.cursor()
        try:
            cur.execute("SELECT 1")
            cur.fetchone()
        finally:
            cur.close()
        _set_readiness_state(True, "READY", None)
        return {
            "ready": True,
            "status": "READY",
            "pool_size": settings.MYSQL_POOL_SIZE,
            "warmed_connections": int(_READINESS_CACHE["warmed_connections"]),
        }
    except Exception as exc:
        _set_readiness_state(False, "UNAVAILABLE", type(exc).__name__)
        return {
            "ready": False,
            "status": "UNAVAILABLE",
            "pool_size": settings.MYSQL_POOL_SIZE,
            "warmed_connections": int(_READINESS_CACHE["warmed_connections"]),
        }
    finally:
        _safe_close_conn(conn)


def close_pools() -> None:
    """Reset cached pool references cleanly during shutdown or tests."""
    with _POOL_LOCK:
        _POOLS.clear()
    _set_readiness_state(False, "STOPPED", None, warmed=0)


@contextmanager
def connection_scope(db_name: Optional[str] = None):
    existing = _SCOPED_CONN.get()
    if existing is not None:
        yield existing
        return
    conn = get_connection(db_name)
    token = _SCOPED_CONN.set(conn)
    try:
        yield conn
    finally:
        _SCOPED_CONN.reset(token)
        _safe_close_conn(conn)


def _ensure_scoped_db(conn, db_name: str):
    target_db = resolve_db_name(db_name)
    if getattr(conn, "database", None) != target_db:
        cur = conn.cursor()
        try:
            cur.execute(f"USE `{target_db}`")
            conn.database = target_db
        finally:
            cur.close()


def _reconnect_scoped_conn(db_name: str):
    old_conn = _SCOPED_CONN.get()
    _safe_close_conn(old_conn)
    target_db = resolve_db_name(db_name)
    _invalidate_pool(target_db)
    new_conn = get_connection(target_db)
    _SCOPED_CONN.set(new_conn)
    return new_conn


def fetch_one(db_name: str, query: str, params: tuple = ()):
    scoped = _SCOPED_CONN.get()
    if scoped is not None:
        for attempt in range(2):
            conn = _SCOPED_CONN.get()
            cursor = None
            try:
                _ensure_scoped_db(conn, db_name)
                cursor = conn.cursor(dictionary=True)
                cursor.execute(query, params)
                return cursor.fetchone()
            except Exception as exc:
                if attempt == 0 and _is_transient_disconnect(exc):
                    _reconnect_scoped_conn(db_name)
                    continue
                raise
            finally:
                if cursor is not None:
                    cursor.close()

    for attempt in range(2):
        conn = get_connection(db_name)
        cursor = None
        try:
            cursor = conn.cursor(dictionary=True)
            cursor.execute(query, params)
            return cursor.fetchone()
        except Exception as exc:
            if attempt == 0 and _is_transient_disconnect(exc):
                _safe_close_conn(conn)
                conn = None
                _invalidate_pool(resolve_db_name(db_name))
                continue
            raise
        finally:
            if cursor is not None:
                cursor.close()
            _safe_close_conn(conn)


def fetch_all(db_name: str, query: str, params: tuple = ()):
    scoped = _SCOPED_CONN.get()
    if scoped is not None:
        for attempt in range(2):
            conn = _SCOPED_CONN.get()
            cursor = None
            try:
                _ensure_scoped_db(conn, db_name)
                cursor = conn.cursor(dictionary=True)
                cursor.execute(query, params)
                return cursor.fetchall()
            except Exception as exc:
                if attempt == 0 and _is_transient_disconnect(exc):
                    _reconnect_scoped_conn(db_name)
                    continue
                raise
            finally:
                if cursor is not None:
                    cursor.close()

    for attempt in range(2):
        conn = get_connection(db_name)
        cursor = None
        try:
            cursor = conn.cursor(dictionary=True)
            cursor.execute(query, params)
            return cursor.fetchall()
        except Exception as exc:
            if attempt == 0 and _is_transient_disconnect(exc):
                _safe_close_conn(conn)
                conn = None
                _invalidate_pool(resolve_db_name(db_name))
                continue
            raise
        finally:
            if cursor is not None:
                cursor.close()
            _safe_close_conn(conn)


def execute_insert_or_update(db_name: str, query: str, params: tuple = ()):
    scoped = _SCOPED_CONN.get()
    if scoped is not None:
        for attempt in range(2):
            conn = _SCOPED_CONN.get()
            cursor = None
            try:
                _ensure_scoped_db(conn, db_name)
                cursor = conn.cursor()
                cursor.execute(query, params)
                conn.commit()
                return cursor.lastrowid
            except Exception as exc:
                if attempt == 0 and _is_transient_disconnect(exc):
                    _reconnect_scoped_conn(db_name)
                    continue
                raise
            finally:
                if cursor is not None:
                    cursor.close()

    for attempt in range(2):
        conn = get_connection(db_name)
        cursor = None
        try:
            cursor = conn.cursor()
            cursor.execute(query, params)
            conn.commit()
            return cursor.lastrowid
        except Exception as exc:
            if attempt == 0 and _is_transient_disconnect(exc):
                _safe_close_conn(conn)
                conn = None
                _invalidate_pool(resolve_db_name(db_name))
                continue
            raise
        finally:
            if cursor is not None:
                cursor.close()
            _safe_close_conn(conn)
