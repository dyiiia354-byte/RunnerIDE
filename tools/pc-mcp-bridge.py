#!/usr/bin/env python3
"""
Runner IDE — PC MCP Bridge (Streamable HTTP JSON-RPC 2.0, MCP 2025-03-26).

Поднимает лёгкий локальный MCP-сервер на ПК (только стандартная библиотека Python 3)
и печатает ссылку `runner-mcp://connect?...` + QR-код для быстрого подключения
из Runner IDE (Настройки -> MCP-серверы -> Подключить ПК).

Примеры:
  python3 tools/pc-mcp-bridge.py --root .
  python3 tools/pc-mcp-bridge.py --root ~/projects/my-app --port 8765 --allow-write --allow-shell
"""

import argparse
import hmac
import json
import os
import secrets
import shutil
import socket
import subprocess
import sys
import urllib.parse
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

PROTOCOL_VERSION = "2025-03-26"
MAX_READ_BYTES = 128 * 1024
MAX_OUTPUT_CHARS = 16_000


def detect_lan_ip() -> str:
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("8.8.8.8", 80))
            ip = s.getsockname()[0]
            if ip and not ip.startswith("127."):
                return ip
    except OSError:
        pass
    return "127.0.0.1"


def safe_resolve(root: Path, rel_path: str) -> Path:
    candidate = (root / (rel_path or ".")).resolve()
    root_resolved = root.resolve()
    if candidate != root_resolved and root_resolved not in candidate.parents:
        raise PermissionError(f"Path escapes workspace root: {rel_path}")
    return candidate


def print_qr(payload: str) -> None:
    try:
        import qrcode  # type: ignore

        qr = qrcode.QRCode(border=1)
        qr.add_data(payload)
        qr.make(fit=True)
        qr.print_ascii(invert=True)
        return
    except Exception:
        pass

    if shutil.which("qrencode"):
        try:
            subprocess.run(["qrencode", "-t", "ANSIUTF8", payload], check=False)
            return
        except Exception:
            pass

    print("(Установите `pip install qrcode` или `qrencode` для вывода QR в терминал — ссылку выше можно скопировать напрямую.)")


def build_tools_spec(allow_write: bool, allow_shell: bool) -> list[dict]:
    tools = [
        {
            "name": "pc_list_dir",
            "description": "Показать файлы и папки в каталоге на ПК внутри рабочей папки.",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "path": {"type": "string", "description": "Относительный путь (по умолчанию '.')"}
                },
            },
        },
        {
            "name": "pc_read_file",
            "description": "Прочитать текстовый файл на ПК (до 128 КБ).",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "path": {"type": "string", "description": "Относительный путь к файлу"}
                },
                "required": ["path"],
            },
        },
    ]
    if allow_write:
        tools.append(
            {
                "name": "pc_write_file",
                "description": "Записать или перезаписать текстовый файл на ПК внутри рабочей папки.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "path": {"type": "string", "description": "Относительный путь к файлу"},
                        "content": {"type": "string", "description": "Новое содержимое файла"},
                    },
                    "required": ["path", "content"],
                },
            }
        )
    if allow_shell:
        tools.append(
            {
                "name": "pc_run_shell",
                "description": "Выполнить shell-команду на ПК в рабочей папке (например git, pytest, gradle, cargo).",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "command": {"type": "string", "description": "Команда для выполнения"},
                        "timeout_sec": {"type": "integer", "description": "Таймаут в секундах (по умолчанию 60, макс 300)"},
                    },
                    "required": ["command"],
                },
            }
        )
    return tools


def make_handler(root: Path, token: str, allow_write: bool, allow_shell: bool):
    session_id = uuid.uuid4().hex
    tools_spec = build_tools_spec(allow_write, allow_shell)

    class McpBridgeHandler(BaseHTTPRequestHandler):
        def log_message(self, fmt: str, *args) -> None:
            sys.stderr.write(f"[pc-mcp-bridge] {self.address_string()} - {fmt % args}\n")

        def _send_json(self, status: int, payload: dict) -> None:
            body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Mcp-Session-Id", session_id)
            self.end_headers()
            self.wfile.write(body)

        def _check_auth(self) -> bool:
            auth = self.headers.get("Authorization", "")
            expected = f"Bearer {token}"
            return hmac.compare_digest(auth.encode("utf-8"), expected.encode("utf-8"))

        def do_POST(self) -> None:
            if not self._check_auth():
                self._send_json(401, {"error": "Unauthorized"})
                return

            length = int(self.headers.get("Content-Length", "0") or "0")
            raw = self.rfile.read(min(length, 2 * 1024 * 1024))
            try:
                req = json.loads(raw.decode("utf-8"))
            except Exception as exc:
                self._send_json(400, {"jsonrpc": "2.0", "id": None, "error": {"code": -32700, "message": str(exc)}})
                return

            rpc_id = req.get("id")
            method = req.get("method", "")
            params = req.get("params") or {}

            if method == "initialize":
                self._send_json(
                    200,
                    {
                        "jsonrpc": "2.0",
                        "id": rpc_id,
                        "result": {
                            "protocolVersion": PROTOCOL_VERSION,
                            "capabilities": {"tools": {}},
                            "serverInfo": {"name": "runner-pc-bridge", "version": "1.0.0"},
                        },
                    },
                )
                return

            if method == "notifications/initialized":
                self.send_response(202)
                self.send_header("Mcp-Session-Id", session_id)
                self.end_headers()
                return

            if method == "tools/list":
                self._send_json(200, {"jsonrpc": "2.0", "id": rpc_id, "result": {"tools": tools_spec}})
                return

            if method == "tools/call":
                name = params.get("name", "")
                args = params.get("arguments") or {}
                try:
                    text = self._dispatch_tool(name, args)
                    self._send_json(
                        200,
                        {
                            "jsonrpc": "2.0",
                            "id": rpc_id,
                            "result": {"content": [{"type": "text", "text": text}], "isError": False},
                        },
                    )
                except Exception as exc:
                    self._send_json(
                        200,
                        {
                            "jsonrpc": "2.0",
                            "id": rpc_id,
                            "result": {"content": [{"type": "text", "text": f"Error: {exc}"}], "isError": True},
                        },
                    )
                return

            self._send_json(
                200,
                {"jsonrpc": "2.0", "id": rpc_id, "error": {"code": -32601, "message": f"Unknown method: {method}"}},
            )

        def _dispatch_tool(self, name: str, args: dict) -> str:
            if name == "pc_list_dir":
                target = safe_resolve(root, str(args.get("path", ".")))
                if not target.is_dir():
                    raise ValueError(f"Not a directory: {target}")
                entries = sorted(target.iterdir(), key=lambda p: (not p.is_dir(), p.name.lower()))
                lines = [f"{'[DIR] ' if e.is_dir() else ''}{e.name}" for e in entries[:200]]
                return "\n".join(lines) or "(empty)"

            if name == "pc_read_file":
                target = safe_resolve(root, str(args.get("path", "")))
                if not target.is_file():
                    raise FileNotFoundError(f"File not found: {target}")
                data = target.read_bytes()[:MAX_READ_BYTES]
                return data.decode("utf-8", errors="replace")

            if name == "pc_write_file":
                if not allow_write:
                    raise PermissionError("Write access is disabled (restart with --allow-write).")
                target = safe_resolve(root, str(args.get("path", "")))
                target.parent.mkdir(parents=True, exist_ok=True)
                content = str(args.get("content", ""))
                target.write_text(content, encoding="utf-8")
                return f"Written {len(content)} chars to {target.relative_to(root.resolve())}"

            if name == "pc_run_shell":
                if not allow_shell:
                    raise PermissionError("Shell execution is disabled (restart with --allow-shell).")
                cmd = str(args.get("command", "")).strip()
                if not cmd:
                    raise ValueError("Empty command")
                timeout = max(1, min(int(args.get("timeout_sec", 60)), 300))
                proc = subprocess.run(
                    cmd,
                    shell=True,
                    cwd=str(root.resolve()),
                    capture_output=True,
                    text=True,
                    timeout=timeout,
                )
                out = (proc.stdout or "") + (("\n[stderr]\n" + proc.stderr) if proc.stderr else "")
                return f"exit_code={proc.returncode}\n{out[:MAX_OUTPUT_CHARS]}"

            raise ValueError(f"Unknown tool: {name}")

    return McpBridgeHandler


def main() -> None:
    parser = argparse.ArgumentParser(description="Runner IDE PC MCP Bridge")
    parser.add_argument("--root", default=".", help="Workspace root directory (default: .)")
    parser.add_argument("--host", default="0.0.0.0", help="Bind host (default: 0.0.0.0)")
    parser.add_argument("--port", type=int, default=8765, help="Bind port (default: 8765)")
    parser.add_argument("--name", default=socket.gethostname(), help="Display name in Runner IDE")
    parser.add_argument("--token", default="", help="Bearer token (auto-generated if omitted)")
    parser.add_argument("--allow-write", action="store_true", help="Enable pc_write_file tool")
    parser.add_argument("--allow-shell", action="store_true", help="Enable pc_run_shell tool")
    args = parser.parse_args()

    root = Path(args.root).resolve()
    if not root.is_dir():
        sys.exit(f"Workspace directory does not exist: {root}")

    token = args.token.strip() or secrets.token_urlsafe(24)
    lan_ip = detect_lan_ip()
    endpoint_url = f"http://{lan_ip}:{args.port}/mcp"
    connect_uri = (
        "runner-mcp://connect?"
        + urllib.parse.urlencode({"url": endpoint_url, "token": token, "name": args.name})
    )

    print("=== Runner IDE PC MCP Bridge ===")
    print(f"Workspace : {root}")
    print(f"Endpoint  : {endpoint_url}")
    print(f"Modes     : read=ON, write={'ON' if args.allow_write else 'OFF'}, shell={'ON' if args.allow_shell else 'OFF'}")
    print(f"Connect   : {connect_uri}\n")
    print_qr(connect_uri)
    print("\nОткройте Runner IDE -> Настройки -> MCP-серверы -> Подключить ПК и вставьте ссылку.")
    print("Нажмите Ctrl+C для остановки.")

    server = ThreadingHTTPServer(
        (args.host, args.port),
        make_handler(root, token, args.allow_write, args.allow_shell),
    )
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nStopped.")


if __name__ == "__main__":
    main()
