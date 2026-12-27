import os


class Settings:
    SERVICE_NAME: str = "ML-SERVICE"
    PORT: int = int(os.environ.get("PORT", "8090"))

    MYSQL_HOST: str = (os.environ.get("MYSQL_HOST") or os.environ.get("DB_HOST") or "localhost").strip()
    MYSQL_PORT: int = int(os.environ.get("MYSQL_PORT") or os.environ.get("DB_PORT") or "3306")
    MYSQL_USER: str = (os.environ.get("MYSQL_USER") or os.environ.get("DB_USERNAME") or "root").strip()
    MYSQL_PASSWORD: str = (
        os.environ["MYSQL_PASSWORD"]
        if "MYSQL_PASSWORD" in os.environ
        else os.environ.get("DB_PASSWORD", "")
    )
    MYSQL_DATABASE: str = (os.environ.get("MYSQL_DATABASE") or os.environ.get("DB_NAME") or "attendance_ml_db").strip()
    MYSQL_DB_PREFIX: str = os.environ.get("MYSQL_DB_PREFIX", "").strip()
    DB_TIMEZONE: str = os.environ.get("ATTENDANCE_DB_TIMEZONE", "UTC").strip() or "UTC"

    MYSQL_SSL_CA: str = (os.environ.get("MYSQL_SSL_CA") or os.environ.get("DB_SSL_CA") or "").strip()
    _ssl_enabled_env: str = os.environ.get("MYSQL_SSL_ENABLED", "").strip().lower()
    _ssl_mode_env: str = (os.environ.get("MYSQL_SSL_MODE") or os.environ.get("DB_SSL_MODE") or "").strip().upper()
    MYSQL_SSL_ENABLED: bool = (
        _ssl_enabled_env in ("1", "true", "yes", "on")
        or _ssl_mode_env in ("REQUIRED", "VERIFY_CA", "VERIFY_IDENTITY")
        or bool(MYSQL_SSL_CA)
        or MYSQL_HOST.endswith(".tidbcloud.com")
    ) and _ssl_enabled_env not in ("0", "false", "no", "off")
    MYSQL_SSL_VERIFY_CERT: bool = os.environ.get("MYSQL_SSL_VERIFY_CERT", "true").strip().lower() in (
        "1", "true", "yes", "on"
    )
    MYSQL_SSL_VERIFY_IDENTITY: bool = os.environ.get("MYSQL_SSL_VERIFY_IDENTITY", "true").strip().lower() in (
        "1", "true", "yes", "on"
    )
    MYSQL_CONNECT_TIMEOUT: int = int(os.environ.get("MYSQL_CONNECT_TIMEOUT", "20"))
    MYSQL_POOL_SIZE: int = max(1, min(10, int(os.environ.get("MYSQL_POOL_SIZE", "2"))))
    MYSQL_POOL_ACQUIRE_RETRIES: int = max(0, int(os.environ.get("MYSQL_POOL_ACQUIRE_RETRIES", "3")))
    MYSQL_POOL_BACKOFF_BASE_MS: int = max(10, int(os.environ.get("MYSQL_POOL_BACKOFF_BASE_MS", "150")))
    MYSQL_WARMUP_ENABLED: bool = os.environ.get("MYSQL_WARMUP_ENABLED", "true").strip().lower() in (
        "1", "true", "yes", "on"
    )
    MYSQL_WARMUP_CONNECTIONS: int = max(1, int(os.environ.get("MYSQL_WARMUP_CONNECTIONS", "1")))
    MYSQL_WARMUP_RETRY_ATTEMPTS: int = max(1, int(os.environ.get("MYSQL_WARMUP_RETRY_ATTEMPTS", "3")))
    MYSQL_READINESS_CACHE_SECONDS: float = max(0.0, float(os.environ.get("MYSQL_READINESS_CACHE_SECONDS", "5.0")))

    JWT_SECRET: str = os.environ.get("JWT_SECRET", "").strip()

    EUREKA_SERVER: str = os.environ.get("EUREKA_SERVER", "http://localhost:8761/eureka/")

    def __repr__(self) -> str:
        return (
            f"Settings(SERVICE_NAME={self.SERVICE_NAME!r}, PORT={self.PORT!r}, "
            f"MYSQL_HOST={self.MYSQL_HOST!r}, MYSQL_PORT={self.MYSQL_PORT!r}, "
            f"MYSQL_DATABASE={self.MYSQL_DATABASE!r}, MYSQL_SSL_ENABLED={self.MYSQL_SSL_ENABLED!r})"
        )


settings = Settings()
