"""Main entry point for the MUSE Windows 11 Python Agent."""
import asyncio
import json
from pathlib import Path
import sys
import websockets

ROOT_DIR = Path(__file__).resolve().parent.parent
if str(ROOT_DIR) not in sys.path:
    sys.path.insert(0, str(ROOT_DIR))

from windows_agent.chrome_bridge import ChromeBridgeServer
from windows_agent.config import AgentConfig
from windows_agent.executor import WindowsExecutor


async def run_agent() -> None:
    config = AgentConfig()
    executor = WindowsExecutor(config)
    bridge = ChromeBridgeServer(config.chrome_bridge_host, config.chrome_bridge_port)
    await bridge.start()

    if not config.device_token:
        print(
            "[MUSE Windows Agent] WARNING: MUSE_DEVICE_TOKEN is not set.\n"
            "Pair first with: python windows_agent/pair_cli.py --backend "
            f"{config.backend_url}"
        )

    capabilities = [
        "launch_app",
        "close_app",
        "open_website",
        "files",
        "documents",
        "python_exec",
        "terminal",
        "screenshot",
        "chrome_bridge",
    ]

    while True:
        try:
            async with websockets.connect(config.ws_url) as ws:
                await ws.send(
                    json.dumps(
                        {
                            "type": "auth",
                            "token": config.device_token,
                            "device_type": "windows",
                            "device_name": config.device_name,
                            "capabilities": capabilities,
                        }
                    )
                )
                print(f"[MUSE Windows Agent] Connected to {config.ws_url} as '{config.device_name}'")

                async def status_loop() -> None:
                    while True:
                        status = executor.get_system_status()
                        status["chrome_extension_connected"] = bridge.is_connected
                        await ws.send(json.dumps({"type": "status_update", "status": status}))
                        await asyncio.sleep(20)

                status_task = asyncio.create_task(status_loop())
                try:
                    async for raw in ws:
                        msg = json.loads(raw)
                        mtype = msg.get("type")
                        if mtype == "execute_action":
                            req_id = msg.get("request_id", "")
                            action = msg.get("action", "")
                            params = msg.get("params") or {}
                            result = await asyncio.to_thread(executor.execute, action, params)
                            await ws.send(
                                json.dumps(
                                    {
                                        "type": "action_result",
                                        "request_id": req_id,
                                        "result": result,
                                    }
                                )
                            )
                        elif mtype == "chrome_relay":
                            req_id = msg.get("request_id", "")
                            action = msg.get("action", "")
                            params = msg.get("params") or {}
                            result = await bridge.relay_action(req_id, action, params)
                            await ws.send(
                                json.dumps(
                                    {
                                        "type": "action_result",
                                        "request_id": req_id,
                                        "result": result,
                                    }
                                )
                            )
                        elif mtype == "error":
                            print(f"[MUSE Windows Agent] Backend error: {msg.get('error')}")
                            break
                finally:
                    status_task.cancel()
        except Exception as exc:
            print(f"[MUSE Windows Agent] Connection lost ({exc}). Retrying in 5s...")
            await asyncio.sleep(5)


if __name__ == "__main__":
    try:
        asyncio.run(run_agent())
    except KeyboardInterrupt:
        print("\n[MUSE Windows Agent] Stopped safely.")
