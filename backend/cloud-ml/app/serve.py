"""Dual-stack Uvicorn entrypoint for cloud-ml.

When HOST is "::" (default), opens an explicit AF_INET6 socket with
IPV6_V6ONLY=0 so both IPv4 (127.0.0.1 Docker healthchecks / local callers) and
IPv6 (Railway WireGuard *.railway.internal private networking) are accepted.
Uvicorn's default --host :: sets IPV6_V6ONLY=1 via asyncio, which refuses IPv4.
Falls back to IPv4 0.0.0.0 only if IPv6 is unavailable in the host kernel.
"""

import os
import socket
import uvicorn


def _create_dual_stack_socket(port: int) -> socket.socket | None:
    sock = None
    try:
        sock = socket.socket(socket.AF_INET6, socket.SOCK_STREAM)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        sock.setsockopt(socket.IPPROTO_IPV6, socket.IPV6_V6ONLY, 0)
        sock.bind(("::", port))
        sock.listen(2048)
        sock.setblocking(False)
        return sock
    except OSError:
        if sock is not None:
            sock.close()
        return None


def main() -> None:
    host = os.getenv("HOST", "::").strip() or "::"
    port = int(os.getenv("PORT", "8090"))
    if host == "::":
        sock = _create_dual_stack_socket(port)
        if sock is not None:
            cfg = uvicorn.Config("app.main:app", host="::", port=port, workers=1, access_log=False)
            try:
                uvicorn.Server(cfg).run(sockets=[sock])
            finally:
                sock.close()
            return
        host = "0.0.0.0"

    uvicorn.run("app.main:app", host=host, port=port, workers=1, access_log=False)


if __name__ == "__main__":
    main()
