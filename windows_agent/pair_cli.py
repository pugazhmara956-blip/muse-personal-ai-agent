"""Interactive CLI pairing helper for MUSE Windows 11 Agent."""
import argparse
import sys
import httpx
import qrcode


def main() -> None:
    parser = argparse.ArgumentParser(description="Pair this Windows laptop with your MUSE backend.")
    parser.add_argument("--backend", default="http://127.0.0.1:8000", help="MUSE backend base URL")
    parser.add_argument("--code", default="", help="8-character pairing code from MUSE dashboard/phone")
    parser.add_argument("--name", default="My-Windows-Laptop", help="Friendly device name")
    parser.add_argument("--create-phone-qr", action="store_true", help="Display a QR code in terminal to pair Android")
    args = parser.parse_args()

    backend = args.backend.rstrip("/")

    if args.create_phone_qr:
        r = httpx.post(
            f"{backend}/api/pairing/create",
            json={"label": "Android Phone", "expected_device_type": "android", "server_url": backend},
            timeout=10.0,
        )
        r.raise_for_status()
        data = r.json()
        print(f"\n=== MUSE Android Pairing Code: {data['code']} ===")
        print(f"Server URL: {data['server_url']}\n")
        qr = qrcode.QRCode(border=1)
        qr.add_data(data["qr_payload"])
        qr.print_ascii(invert=True)
        return

    code = args.code.strip()
    if not code:
        code = input("Enter pairing code from MUSE dashboard (e.g. ABCD-1234): ").strip()
    if not code:
        print("Pairing code is required.")
        sys.exit(1)

    r = httpx.post(
        f"{backend}/api/pairing/redeem",
        json={
            "code": code,
            "device_name": args.name,
            "device_type": "windows",
            "capabilities": [
                "launch_app",
                "close_app",
                "open_website",
                "files",
                "documents",
                "python_exec",
                "terminal",
                "screenshot",
                "chrome_bridge",
            ],
        },
        timeout=10.0,
    )
    if r.status_code != 200:
        print(f"Pairing failed ({r.status_code}): {r.text}")
        sys.exit(1)
    data = r.json()
    print("\nPairing successful!")
    print("Add this line to your .env file (DO NOT share or commit it):")
    print(f"MUSE_DEVICE_TOKEN={data['device_token']}")
    print(f"MUSE_BACKEND_URL={backend}")


if __name__ == "__main__":
    main()
