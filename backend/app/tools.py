"""Gemini Interactions API tool declarations for MUSE."""
from typing import Any, Dict, List

# Actions that require explicit user confirmation before executing on devices
HIGH_RISK_WINDOWS_ACTIONS = {
    "delete_file",
    "delete_folder",
    "close_app_force",
    "run_terminal_command",
}

HIGH_RISK_CHROME_ACTIONS = {
    "submit_purchase",
    "send_email",
    "send_message",
    "submit_payment",
    "delete_account_data",
}


def get_muse_function_tools() -> List[Dict[str, Any]]:
    """Return function tool schemas formatted for google-genai Interactions API."""
    return [
        {
            "type": "function",
            "name": "web_search",
            "description": (
                "Search the live web for current information, news, prices, products, tutorials, "
                "weather, documentation, or factual verification."
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "query": {"type": "string", "description": "Search query string."},
                    "max_results": {
                        "type": "integer",
                        "description": "Number of search results (1-8).",
                    },
                },
                "required": ["query"],
            },
        },
        {
            "type": "function",
            "name": "save_memory",
            "description": (
                "Save a helpful non-sensitive personal fact, user preference, preferred language, "
                "active project, or user-approved note into persistent cross-device memory. "
                "NEVER save passwords, API keys, OTPs, payment info, or secrets."
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "category": {
                        "type": "string",
                        "enum": ["preference", "language", "project", "task", "note"],
                    },
                    "key": {"type": "string", "description": "Short label for the memory."},
                    "value": {"type": "string", "description": "Memory content."},
                },
                "required": ["category", "key", "value"],
            },
        },
        {
            "type": "function",
            "name": "search_memory",
            "description": "Search saved personal memories by keyword or category.",
            "parameters": {
                "type": "object",
                "properties": {
                    "query": {"type": "string", "description": "Keyword to search in memory."},
                    "category": {
                        "type": "string",
                        "enum": ["preference", "language", "project", "task", "note"],
                    },
                },
            },
        },
        {
            "type": "function",
            "name": "windows_agent_action",
            "description": (
                "Execute an action on the user's paired Windows 11 laptop. Supported actions: "
                "launch_app, close_app, open_website, list_files, read_file, write_file, "
                "create_folder, create_document, run_python_script, run_terminal_command, "
                "capture_screenshot, get_system_status, search_project_files. "
                "Destructive operations automatically trigger user approval."
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "action": {
                        "type": "string",
                        "enum": [
                            "launch_app",
                            "close_app",
                            "open_website",
                            "list_files",
                            "read_file",
                            "write_file",
                            "create_folder",
                            "create_document",
                            "run_python_script",
                            "run_terminal_command",
                            "capture_screenshot",
                            "get_system_status",
                            "search_project_files",
                            "delete_file",
                        ],
                    },
                    "params": {
                        "type": "object",
                        "description": (
                            "Action parameters, e.g. {app_name}, {url}, {path, content}, "
                            "{command}, {script_code}, {filename, title, body}."
                        ),
                    },
                    "reason": {
                        "type": "string",
                        "description": "Short user-friendly explanation of why this action is needed.",
                    },
                },
                "required": ["action", "params"],
            },
        },
        {
            "type": "function",
            "name": "chrome_browser_action",
            "description": (
                "Interact with the user's live Google Chrome browser and currently open tabs. "
                "Supported actions: list_tabs, inspect_active_tab, switch_tab, open_url, "
                "click_element, enter_text, fill_form, scroll_page, search_site, read_page_text, "
                "download_file, go_back, reload_tab. "
                "Never bypass CAPTCHA, OTP, 2FA, or payment security."
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "action": {
                        "type": "string",
                        "enum": [
                            "list_tabs",
                            "inspect_active_tab",
                            "switch_tab",
                            "open_url",
                            "click_element",
                            "enter_text",
                            "fill_form",
                            "scroll_page",
                            "search_site",
                            "read_page_text",
                            "download_file",
                            "go_back",
                            "reload_tab",
                            "send_email",
                            "submit_purchase",
                        ],
                    },
                    "params": {
                        "type": "object",
                        "description": (
                            "Action parameters, e.g. {url}, {tab_id}, {selector, muse_id, text}, "
                            "{fields: [{selector, value}]}, {direction, amount}, {site, query}."
                        ),
                    },
                    "reason": {
                        "type": "string",
                        "description": "Short explanation of what you are doing in Chrome.",
                    },
                },
                "required": ["action", "params"],
            },
        },
        {
            "type": "function",
            "name": "android_phone_action",
            "description": (
                "Perform a supported action on the user's paired Android smartphone. "
                "Actions: launch_app, open_settings, get_device_status, read_notifications, "
                "accessibility_read_screen, accessibility_click, accessibility_type, "
                "accessibility_scroll, accessibility_global_action."
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "action": {
                        "type": "string",
                        "enum": [
                            "launch_app",
                            "open_settings",
                            "get_device_status",
                            "read_notifications",
                            "accessibility_read_screen",
                            "accessibility_click",
                            "accessibility_type",
                            "accessibility_scroll",
                            "accessibility_global_action",
                        ],
                    },
                    "params": {
                        "type": "object",
                        "description": "Action parameters, e.g. {package_name}, {setting}, {text}, {direction}.",
                    },
                },
                "required": ["action", "params"],
            },
        },
    ]
