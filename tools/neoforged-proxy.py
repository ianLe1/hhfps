#!/usr/bin/env python3
"""Local HTTPS CONNECT proxy used during development.

Why: this machine's DNS intermittently returns poisoned answers for
maven.neoforged.net, and the IPv4 CDN path resets TLS handshakes. The proxy
pins the known-good CDN addresses for that host (IPv6 first) with retries,
and forwards everything else directly with IPv6 preference.

Usage: python3 tools/neoforged-proxy.py [port]   (default 8899)
Then point Gradle at it via gradle.properties:
  systemProp.https.proxyHost=127.0.0.1
  systemProp.https.proxyPort=8899
"""
import socket
import socketserver
import select
import sys

PINNED = {
    "maven.neoforged.net": [
        "2a02:6ea0:c000::23",
        "2a02:6ea0:c000::24",
        "195.181.172.2",
        "195.181.172.5",
    ],
}

def open_upstream(host: str, port: int):
    for attempt in range(3):
        cands = list(PINNED.get(host, []))
        try:
            infos = socket.getaddrinfo(host, port, proto=socket.IPPROTO_TCP)
            infos.sort(key=lambda i: 0 if i[0] == socket.AF_INET6 else 1)
            cands += [sa[0] for (_f, _t, _p, _c, sa) in infos]
        except OSError:
            pass
        seen = set()
        for ip in cands:
            if ip in seen:
                continue
            seen.add(ip)
            try:
                s = socket.create_connection((ip, port), timeout=6)
                s.settimeout(None)
                return s
            except OSError:
                continue
        if attempt < 2:
            import time
            time.sleep(0.3)
    return None


class Handler(socketserver.BaseRequestHandler):
    def handle(self):
        client = self.request
        client.settimeout(20)
        buf = b""
        try:
            while b"\r\n\r\n" not in buf:
                data = client.recv(65536)
                if not data:
                    return
                buf += data
        except OSError:
            return
        header, rest = buf.split(b"\r\n\r\n", 1)
        lines = header.split(b"\r\n")
        first = lines[0].decode("latin-1", "replace").split()
        if len(first) < 2 or first[0] != "CONNECT":
            client.sendall(b"HTTP/1.1 405 Method Not Allowed\r\n\r\n")
            return
        host, _, port = first[1].rpartition(":")
        if not host or not port:
            client.sendall(b"HTTP/1.1 400 Bad Request\r\n\r\n")
            return
        upstream = open_upstream(host, int(port))
        if upstream is None:
            client.sendall(b"HTTP/1.1 502 Bad Gateway\r\n\r\n")
            return
        client.sendall(b"HTTP/1.1 200 Connection established\r\n\r\n")
        if rest:
            upstream.sendall(rest)
        socks = [client, upstream]
        while True:
            try:
                readable, _, _ = select.select(socks, [], [], 120)
            except OSError:
                return
            if not readable:
                continue
            for sock in readable:
                try:
                    data = sock.recv(262144)
                except OSError:
                    data = b""
                if not data:
                    for s in socks:
                        try:
                            s.close()
                        except OSError:
                            pass
                    return
                other = upstream if sock is client else client
                try:
                    other.sendall(data)
                except OSError:
                    return


def main() -> None:
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8899
    socketserver.ThreadingTCPServer.allow_reuse_address = True
    with socketserver.ThreadingTCPServer(("127.0.0.1", port), Handler) as srv:
        srv.daemon_threads = True
        print(f"neoforged-proxy listening on 127.0.0.1:{port}", flush=True)
        srv.serve_forever()


if __name__ == "__main__":
    main()
