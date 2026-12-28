"""Localhost WebSocket bridge connecting the Chrome MV3 Extension to the Windows Agent."""
import asyncio
import json
from typing import Any, Dict, Optional
import websockets


class ChromeBridgeServer:
    """Listens on 127.0.0.1:8765 for the MUSE Chrome Extension."""

    def __init__(self, host: str = "127.0.0.1", port: int = 8765) -> None:
        self.host = host
        self.port = port
        self._client = None
        self._pending: Dict[str, asyncio.Future] = {}
        self._server = None

    @property
    def is_connected(self) -> bool:
        return self._client is not None

    async def start(self) -> None:
        self._server = await websockets.serve(self._handle_client, self.host, self.port)
        print(f"[MUSE Chrome Bridge] Listening on ws://{self.host}:{self.port}")

    async def stop(self) -> None:
        if self._server:
            self._server.close()
            await self._server.wait_closed()

    async def _handle_client(self, ws) -> None:
        self._client = ws
        print("[MUSE Chrome Bridge] Chrome extension connected.")
        try:
            async for raw in ws:
                data = json.loads(raw)
                if data.get("type") == "action_result":
                    req_id = data.get("request_id", "")
                    fut = self._pending.pop(req_id, None)
                    if fut and not fut.done():
                        fut.set_result(data.get("result") or {"ok": False, "error": "Empty result"})
                elif data.get("type") == "ping":
                    await ws.send(json.dumps({"type": "pong"}))
        except Exception as exc:
            print(f"[MUSE Chrome Bridge] Disconnected: {exc}")
        finally:
            if self._client is ws:
                self._client = None

    async def relay_action(self, request_id: str, action: str, params: Dict[str, Any], timeout: float = 30.0) -> Dict[str, Any]:
        if not self._client:
            return {
                "ok": False,
                "error": "Chrome extension is not connected to the local bridge. Open Chrome and verify the MUSE extension is active.",
            }
        loop = asyncio.get_running_loop()
        fut: asyncio.Future = loop.create_future()
        self._pending[request_id] = fut
        try:
            await self._client.send(
                json.dumps(
                    {
                        "type": "execute_action",
                        "request_id": request_id,
                        "action": action,
                        "params": params,
                    }
                )
            )
            return await asyncio.wait_for(fut, timeout=timeout)
        except asyncio.TimeoutError:
            self._pending.pop(request_id, None)
            return {"ok": False, "error": f"Chrome extension timed out on '{action}'."}
        except Exception as exc:
            self._pending.pop(request_id, None)
            return {"ok": False, "error": f"Chrome bridge error: {exc}"}
