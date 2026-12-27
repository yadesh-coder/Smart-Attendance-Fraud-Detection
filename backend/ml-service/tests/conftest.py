import os

# Test-only JWT signing secret for automated pytest runs (never used in production).
os.environ.setdefault("JWT_SECRET", "pytest-only-smart-attendance-signing-key-32-bytes-min")
