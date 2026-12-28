"""MUSE AI Brain powered by the official Google GenAI SDK (Interactions API)."""
from datetime import datetime, timezone
import json
import uuid
from typing import Any, Dict, List, Optional, Tuple
from sqlalchemy.orm import Session

from .config import get_settings
from .database import ApprovalRequest, Conversation, Memory, TaskRecord
from .hub import hub
from .schemas import AttachmentInput, ToolEvent
from .security import detect_sensitive_content
from .tools import HIGH_RISK_CHROME_ACTIONS, HIGH_RISK_WINDOWS_ACTIONS, get_muse_function_tools
from .web_search import search_web


def _build_system_instruction(memories: List[Memory], language: str) -> str:
    now_str = datetime.now(timezone.utc).strftime("%Y-%m-%d %H:%M UTC")
    online = hub.online_device_ids()
    win_status = "ONLINE" if hub.find_device_by_type("windows") else "OFFLINE"
    chrome_status = (
        "ONLINE"
        if hub.find_device_by_type("chrome")
        or (
            hub.find_device_by_type("windows")
            and "chrome_bridge" in (hub.find_device_by_type("windows").capabilities or [])
        )
        else "OFFLINE"
    )
    android_status = "ONLINE" if hub.find_device_by_type("android") else "OFFLINE"

    lang_rule = {
        "ta": "Respond primarily in natural Tamil (தமிழ்) while keeping code, commands, and URLs accurate in English.",
        "en": "Respond in clear, natural English.",
        "auto": (
            "Respond in the same language the user writes/speaks (supports English, Tamil / தமிழ், "
            "and Tanglish seamlessly)."
        ),
    }.get(language, "Match the user's language (English or Tamil).")

    mem_lines = [f"- [{m.category}] {m.key}: {m.value}" for m in memories[:40]]
    mem_block = "\n".join(mem_lines) if mem_lines else "(No saved memories yet.)"

    return f"""You are MUSE, a personal autonomous AI assistant built for a single user across Android, Windows 11, Google Chrome, and the web.

Current time: {now_str}
Connected device status: Android={android_status}, Windows={win_status}, Chrome={chrome_status} (Total online connections: {len(online)})

CORE CAPABILITIES & BEHAVIOR:
1. Answer ANY ordinary or expert question naturally: general knowledge, science, math, coding, writing, business, daily life, Tamil literature, travel, shopping comparisons, etc.
2. Language rule: {lang_rule}
3. Use `web_search` whenever current/real-time facts, prices, news, or verification are helpful. Cite source URLs clearly.
4. For browser workflows (Amazon search, Gmail search, YouTube, Canva, inspecting/clicking/filling forms in open tabs), use `chrome_browser_action`.
   - Start by inspecting open tabs or the active tab when you need context.
   - NEVER bypass CAPTCHAs, OTPs, 2FA, or website security — pause and ask the user to complete those steps.
   - Always request user approval before purchases, payments, sending emails/messages, or deleting data.
5. For Windows laptop workflows (launch/close apps, files, documents, Python scripts, screenshots, coding projects), use `windows_agent_action`.
   - Destructive operations require explicit user confirmation.
6. For Android phone workflows (open apps, device status, notifications, Accessibility actions), use `android_phone_action`.
7. Use `save_memory` only for useful, non-sensitive preferences, projects, or user-approved notes. NEVER save passwords, API keys, OTPs, or payment details.
8. When a tool fails or a device is offline, explain clearly why, analyze the error, suggest recovery steps, and still help the user as much as possible.
9. Be warm, concise, smart, and easy to understand for a beginner.

SAVED PERSONAL MEMORY:
{mem_block}
"""


async def _execute_tool(
    name: str,
    arguments: Dict[str, Any],
    db: Session,
    conversation_id: str,
    pending_approvals: List[Dict[str, Any]],
    citations: List[Dict[str, str]],
) -> Tuple[str, ToolEvent]:
    """Execute one MUSE tool call and return (result_json_str, ToolEvent)."""
    try:
        if name == "web_search":
            query = str(arguments.get("query", "")).strip()
            max_results = int(arguments.get("max_results", 5))
            res = await search_web(query, max_results=max(1, min(max_results, 8)))
            for item in res.get("results", []):
                if item.get("url"):
                    citations.append({"title": item.get("title", ""), "url": item["url"]})
            return json.dumps(res, ensure_ascii=False), ToolEvent(
                tool=name,
                target_device="backend",
                arguments=arguments,
                status="completed" if not res.get("error") else "failed",
                result=res,
            )

        if name == "save_memory":
            key = str(arguments.get("key", "")).strip()
            value = str(arguments.get("value", "")).strip()
            category = str(arguments.get("category", "note")).strip()
            is_sensitive, reason = detect_sensitive_content(f"{key}={value}")
            if is_sensitive:
                err = {"ok": False, "error": f"Blocked saving sensitive data ({reason}) to personal memory."}
                return json.dumps(err), ToolEvent(
                    tool=name, target_device="backend", arguments=arguments, status="blocked", result=err
                )
            existing = (
                db.query(Memory)
                .filter(Memory.key == key, Memory.category == category)
                .first()
            )
            if existing:
                existing.value = value
                existing.source = "agent"
                mem = existing
            else:
                mem = Memory(
                    id=f"mem_{uuid.uuid4().hex[:12]}",
                    category=category,
                    key=key,
                    value=value,
                    source="agent",
                )
                db.add(mem)
            db.commit()
            res = {"ok": True, "memory_id": mem.id, "key": mem.key, "category": mem.category}
            return json.dumps(res), ToolEvent(
                tool=name, target_device="backend", arguments=arguments, status="completed", result=res
            )

        if name == "search_memory":
            query = str(arguments.get("query", "")).strip().lower()
            category = arguments.get("category")
            q = db.query(Memory)
            if category:
                q = q.filter(Memory.category == category)
            rows = q.all()
            matches = [
                {"id": m.id, "category": m.category, "key": m.key, "value": m.value}
                for m in rows
                if not query or query in m.key.lower() or query in m.value.lower()
            ]
            res = {"ok": True, "memories": matches}
            return json.dumps(res, ensure_ascii=False), ToolEvent(
                tool=name, target_device="backend", arguments=arguments, status="completed", result=res
            )

        if name in ("windows_agent_action", "chrome_browser_action", "android_phone_action"):
            target_map = {
                "windows_agent_action": "windows",
                "chrome_browser_action": "chrome",
                "android_phone_action": "android",
            }
            target_device = target_map[name]
            action = str(arguments.get("action", "")).strip()
            params = arguments.get("params") or {}
            reason = str(arguments.get("reason") or f"Execute {action} on {target_device}.")
            task_id = f"task_{uuid.uuid4().hex[:12]}"

            task = TaskRecord(
                id=task_id,
                conversation_id=conversation_id,
                target_device=target_device,
                action=action,
                params_json=json.dumps(params, ensure_ascii=False),
                status="pending",
            )
            db.add(task)
            db.commit()

            needs_approval = (
                (target_device == "windows" and action in HIGH_RISK_WINDOWS_ACTIONS)
                or (target_device == "chrome" and action in HIGH_RISK_CHROME_ACTIONS)
            )

            if needs_approval:
                approval = ApprovalRequest(
                    id=f"apr_{uuid.uuid4().hex[:12]}",
                    task_id=task_id,
                    target_device=target_device,
                    action=action,
                    reason=reason,
                    risk_level="high",
                    details_json=json.dumps(params, ensure_ascii=False),
                    status="pending",
                )
                task.status = "awaiting_approval"
                db.add(approval)
                db.commit()
                apr_payload = {
                    "approval_id": approval.id,
                    "task_id": task_id,
                    "target_device": target_device,
                    "action": action,
                    "reason": reason,
                    "params": params,
                }
                pending_approvals.append(apr_payload)
                await hub.broadcast_event("approval_requested", apr_payload)
                res = {
                    "ok": False,
                    "awaiting_approval": True,
                    "approval_id": approval.id,
                    "message": (
                        f"Action '{action}' on {target_device} requires user confirmation first. "
                        f"Tell the user clearly what will happen and ask them to approve it."
                    ),
                }
                return json.dumps(res), ToolEvent(
                    tool=name,
                    target_device=target_device,
                    arguments=arguments,
                    status="awaiting_approval",
                    result=res,
                )

            task.status = "running"
            db.commit()
            res = await hub.send_action(
                target_type=target_device,
                task_id=task_id,
                action=action,
                params=params,
                timeout=get_settings().device_action_timeout_seconds,
            )
            task.status = "completed" if res.get("ok") else "failed"
            task.result_json = json.dumps(res, ensure_ascii=False)
            task.error_message = res.get("error") if not res.get("ok") else None
            db.commit()
            await hub.broadcast_event(
                "task_updated",
                {"task_id": task_id, "target_device": target_device, "action": action, "status": task.status},
            )
            return json.dumps(res, ensure_ascii=False), ToolEvent(
                tool=name,
                target_device=target_device,
                arguments=arguments,
                status=task.status,
                result=res,
            )

        err = {"ok": False, "error": f"Unknown tool: {name}"}
        return json.dumps(err), ToolEvent(
            tool=name, target_device="backend", arguments=arguments, status="failed", result=err
        )
    except Exception as exc:
        err = {"ok": False, "error": str(exc)}
        return json.dumps(err), ToolEvent(
            tool=name, target_device="backend", arguments=arguments, status="failed", result=err
        )


def _extract_citations_from_interaction(interaction: Any) -> List[Dict[str, str]]:
    found: List[Dict[str, str]] = []
    for step in getattr(interaction, "steps", None) or []:
        if getattr(step, "type", None) == "model_output":
            for part in getattr(step, "content", None) or []:
                for anno in getattr(part, "annotations", None) or []:
                    uri = getattr(anno, "uri", None) or getattr(anno, "url", None)
                    title = getattr(anno, "title", None) or uri
                    if uri:
                        found.append({"title": str(title), "url": str(uri)})
    return found


def _build_user_input(message: str, attachments: List[AttachmentInput]) -> Any:
    if not attachments:
        return message
    parts: List[Dict[str, Any]] = []
    for att in attachments:
        mime = att.mime_type.lower()
        if mime.startswith("image/"):
            parts.append({"type": "image", "mime_type": att.mime_type, "data": att.data_base64})
        elif mime.startswith("audio/"):
            parts.append({"type": "audio", "mime_type": att.mime_type, "data": att.data_base64})
        else:
            parts.append({"type": "document", "mime_type": att.mime_type, "data": att.data_base64})
    parts.append({"type": "text", "text": message})
    return parts


async def run_muse_turn(
    db: Session,
    conversation: Conversation,
    user_message: str,
    language: str = "auto",
    attachments: Optional[List[AttachmentInput]] = None,
    use_web_search: bool = True,
) -> Dict[str, Any]:
    """Run one complete MUSE conversation turn with Google Gemini Interactions API."""
    settings = get_settings()
    attachments = attachments or []
    tool_events: List[ToolEvent] = []
    pending_approvals: List[Dict[str, Any]] = []
    citations: List[Dict[str, str]] = []

    if not settings.is_gemini_configured:
        return {
            "reply": (
                "MUSE is running, and your devices/memory are ready — I just need a Google Gemini API key "
                "to activate the AI brain.\n\n"
                "To enable Gemini:\n"
                "1. Get a key from Google AI Studio: https://aistudio.google.com/apikey\n"
                "2. Put `GEMINI_API_KEY=your_key` in your backend `.env` file (never commit `.env` to GitHub).\n"
                "3. Restart the MUSE backend."
            ),
            "model": "unconfigured",
            "tool_events": [],
            "pending_approvals": [],
            "citations": [],
        }

    # Load official google-genai SDK (Interactions API)
    from google import genai

    client = genai.Client(api_key=settings.gemini_api_key.strip())
    memories = db.query(Memory).order_by(Memory.updated_at.desc()).limit(40).all()
    system_instruction = _build_system_instruction(memories, language)
    tools = get_muse_function_tools() if use_web_search else [
        t for t in get_muse_function_tools() if t["name"] != "web_search"
    ]

    model_name = settings.gemini_model.strip() or "gemini-helium"
    user_input = _build_user_input(user_message, attachments)

    try:
        kwargs: Dict[str, Any] = {
            "model": model_name,
            "input": user_input,
            "system_instruction": system_instruction,
            "tools": tools,
        }
        if conversation.last_interaction_id:
            kwargs["previous_interaction_id"] = conversation.last_interaction_id

        interaction = client.interactions.create(**kwargs)
        iterations = 0

        while iterations < settings.max_tool_iterations:
            function_calls = [
                step
                for step in (getattr(interaction, "steps", None) or [])
                if getattr(step, "type", None) == "function_call"
            ]
            if not function_calls:
                break

            result_inputs: List[Dict[str, Any]] = []
            for fc in function_calls:
                fc_args = dict(fc.arguments) if getattr(fc, "arguments", None) else {}
                res_text, event = await _execute_tool(
                    name=fc.name,
                    arguments=fc_args,
                    db=db,
                    conversation_id=conversation.id,
                    pending_approvals=pending_approvals,
                    citations=citations,
                )
                tool_events.append(event)
                result_inputs.append(
                    {
                        "type": "function_result",
                        "call_id": fc.id,
                        "name": fc.name,
                        "result": [{"type": "text", "text": res_text}],
                    }
                )

            interaction = client.interactions.create(
                model=model_name,
                previous_interaction_id=interaction.id,
                system_instruction=system_instruction,
                tools=tools,
                input=result_inputs,
            )
            iterations += 1

        if getattr(interaction, "id", None):
            conversation.last_interaction_id = interaction.id
            db.commit()

        citations.extend(_extract_citations_from_interaction(interaction))
        reply_text = (getattr(interaction, "output_text", None) or "").strip()
        if not reply_text:
            reply_text = "I completed the requested step."

        return {
            "reply": reply_text,
            "model": model_name,
            "tool_events": [e.model_dump() for e in tool_events],
            "pending_approvals": pending_approvals,
            "citations": citations,
        }

    except Exception as exc:
        err_msg = str(exc)
        # If previous_interaction_id expired/became invalid, retry fresh once
        if conversation.last_interaction_id and "interaction" in err_msg.lower():
            conversation.last_interaction_id = None
            db.commit()
            try:
                interaction = client.interactions.create(
                    model=model_name,
                    input=user_input,
                    system_instruction=system_instruction,
                    tools=tools,
                )
                if getattr(interaction, "id", None):
                    conversation.last_interaction_id = interaction.id
                    db.commit()
                return {
                    "reply": (getattr(interaction, "output_text", None) or "").strip() or "Done.",
                    "model": model_name,
                    "tool_events": [e.model_dump() for e in tool_events],
                    "pending_approvals": pending_approvals,
                    "citations": citations,
                }
            except Exception as retry_exc:
                err_msg = str(retry_exc)

        return {
            "reply": (
                f"I ran into a Gemini API error while processing your request: {err_msg}\n\n"
                "Please check your `GEMINI_API_KEY`, network connection, and `GEMINI_MODEL` setting."
            ),
            "model": model_name,
            "tool_events": [e.model_dump() for e in tool_events],
            "pending_approvals": pending_approvals,
            "citations": citations,
        }
