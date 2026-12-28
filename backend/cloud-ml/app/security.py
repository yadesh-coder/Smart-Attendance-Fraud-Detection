import hmac
from fastapi import Header, HTTPException, status
from app.config import settings


def verify_internal_secret(x_service_secret: str | None = Header(default=None, alias="X-Service-Secret")) -> None:
    """
    Fail-closed constant-time service-to-service authentication.
    Requires INTERNAL_SERVICE_SECRET >= 32 UTF-8 bytes configured in runtime env.
    """
    configured = settings.INTERNAL_SERVICE_SECRET
    if not configured or len(configured.encode("utf-8")) < 32:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Internal service authentication secret is not configured.",
        )
    if not x_service_secret or not hmac.compare_digest(
        configured.encode("utf-8"), x_service_secret.encode("utf-8")
    ):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid or missing internal service credential.",
        )
