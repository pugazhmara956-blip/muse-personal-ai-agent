"""Real-time WebSocket hub for Android, Windows 11 Agent, Chrome Extension, and Web Dashboard."""
import asyncio
import json
from dataclasses import dataclass, field
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional
from fastapi import WebSocket


@dataclass
class ConnectedDevice:
    device_id: str
    device_name: str
    device_type: str  # android | windows | chrome | web
    websocket: WebSocket
    capabilities: List[str] = field(default_factory=list)
    status: Dict[str, Any] = field(default_factory=dict)
    connected_at: datetime = field(default_factory=lambda: datetime.now(timezone.utc))


class DeviceHub:
    """Manages active WebSocket connections and request/response RPC dispatch."""

    def __init__(self) -> None:
        self._connections: Dict[str, ConnectedDevice] = {}
        self._pending_rpc: Dict[str, asyncio.Future] = {}
        self._lock = asyncio.Lock()

    async def connect(self, dev: ConnectedDevice) -> None:
        async with self._lock:
            self._connections[dev.device_id] = dev
        await self.broadcast_event(
            "device_presence",
            {
                "device_id": dev.device_id,
                "device_name": dev.device_name,
                "device_type": dev.device_type,
                "online": True,
                "capabilities": dev.capabilities,
            },
        )

    async def disconnect(self, device_id: str) -> None:
        removed: Optional[ConnectedDevice] = None
        async with self._lock:
            removed = self._connections.pop(device_id, None)
        if removed:
            await self.broadcast_event(
                "device_presence",
                {
                    "device_id": removed.device_id,
                    "device_name": removed.device_name,
                    "device_type": removed.device_type,
                    "online": False,
                },
            )

    def is_online(self, device_id: str) -> bool:
        return device_id in self._connections

    def online_device_ids(self) -> List[str]:
        return list(self._connections.keys())

    def online_count(self) -> int:
        return len(self._connections)

    def find_device_by_type(self, device_type: str) -> Optional[ConnectedDevice]:
        for dev in self._connections.values():
            if dev.device_type == device_type:
                return dev
        return None

    async def update_status(self, device_id: str, status: Dict[str, Any]) -> None:
        async with self._lock:
            if device_id in self._connections:
                self._connections[device_id].status.update(status)
        await self.broadcast_event(
            "device_status",
            {"device_id": device_id, "status": status},
        )

    async def resolve_rpc(self, request_id: str, payload: Dict[str, Any]) -> bool:
        fut = self._pending_rpc.pop(request_id, None)
        if fut and not fut.done():
            fut.set_result(payload)
            return True
        return False

    async def send_action(
        self,
        target_type: str,
        task_id: str,
        action: str,
        params: Dict[str, Any],
        timeout: float = 35.0,
    ) -> Dict[str, Any]:
        """Dispatch an action to a connected device of the given type and await its result."""
        device = self.find_device_by_type(target_type)
        # Fallback: Chrome actions may be relayed through a connected Windows agent
        via_relay = False
        if device is None and target_type == "chrome":
            win_dev = self.find_device_by_type("windows")
            if win_dev and "chrome_bridge" in win_dev.capabilities:
                device = win_dev
                via_relay = True

        if device is None:
            return {
                "ok": False,
                "error": f"No {target_type} device is currently online. Pair and start the {target_type} agent first.",
                "offline": True,
            }

        loop = asyncio.get_running_loop()
        future: asyncio.Future = loop.create_future()
        self._pending_rpc[task_id] = future

        envelope = {
            "type": "chrome_relay" if via_relay else "execute_action",
            "request_id": task_id,
            "target_device": target_type,
            "action": action,
            "params": params,
        }
        try:
            await device.websocket.send_text(json.dumps(envelope))
            result = await asyncio.wait_for(future, timeout=timeout)
            return result
        except asyncio.TimeoutError:
            self._pending_rpc.pop(task_id, None)
            return {
                "ok": False,
                "error": f"Timed out waiting for {target_type} response to '{action}' ({int(timeout)}s).",
            }
        except Exception as exc:
            self._pending_rpc.pop(task_id, None)
            return {"ok": False, "error": f"Dispatch error to {target_type}: {exc}"}

    async def broadcast_event(self, event_type: str, data: Dict[str, Any]) -> None:
        message = json.dumps(
            {
                "type": "event",
                "event": event_type,
                "data": data,
                "timestamp": datetime.now(timezone.utc).isoformat(),
            }
        )
        dead: List[str] = []
        async with self._lock:
            items = list(self._connections.items())
        for dev_id, dev in items:
            try:
                await dev.websocket.send_text(message)
            except Exception:
                dead.append(dev_id)
        for dev_id in dead:
            async with self._lock:
                self._connections.pop(dev_id, None)


hub = DeviceHub()
