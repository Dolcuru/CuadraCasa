#!/usr/bin/env python3
"""
Sube un AAB firmado de CuadraCasa a Google Play Console usando la API oficial
Google Play Android Developer API v3 (sin dependencias externas fuera de stdlib + cryptography).

Uso:
  python scripts/publish_play.py --check
  python scripts/publish_play.py --aab app/build/outputs/bundle/playRelease/app-play-release.aab \
      --track alpha --notes "Mejoras..." --status completed
  python scripts/publish_play.py --aab ... --track alpha --notes "..." --dry-run
"""

from __future__ import annotations

import argparse
import base64
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding

PACKAGE_NAME = "cl.cuadracasa.app"
TOKEN_URI = "https://oauth2.googleapis.com/token"
SCOPE = "https://www.googleapis.com/auth/androidpublisher"
API_BASE = f"https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{PACKAGE_NAME}"
UPLOAD_BASE = f"https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/{PACKAGE_NAME}"


def _b64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def _read_local_property(repo_root: Path, key: str) -> str | None:
    props_file = repo_root / "local.properties"
    if not props_file.is_file():
        return None
    for raw_line in props_file.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or line.startswith("!"):
            continue
        if "=" not in line:
            continue
        k, v = line.split("=", 1)
        if k.strip() == key:
            return v.strip().replace("\\\\", "\\").replace("\\:", ":")
    return None


def _resolve_key_path(cli_key: str | None) -> Path:
    repo_root = Path(__file__).resolve().parent.parent
    raw = (
        cli_key
        or os.environ.get("PLAY_SERVICE_ACCOUNT_JSON")
        or _read_local_property(repo_root, "PLAY_SERVICE_ACCOUNT_JSON")
    )
    if not raw:
        sys.exit(
            "Error: define PLAY_SERVICE_ACCOUNT_JSON en local.properties, "
            "como variable de entorno o con --key."
        )
    path = Path(raw)
    if not path.is_file():
        sys.exit(f"Error: no se encontró el archivo de clave JSON en: {path}")
    return path


def _fetch_access_token(service_account_path: Path) -> str:
    info = json.loads(service_account_path.read_text(encoding="utf-8"))
    client_email = info["client_email"]
    private_key_pem = info["private_key"].encode("utf-8")
    token_uri = info.get("token_uri", TOKEN_URI)

    now = int(time.time())
    header = _b64url(json.dumps({"alg": "RS256", "typ": "JWT"}).encode("utf-8"))
    claims = _b64url(
        json.dumps(
            {
                "iss": client_email,
                "scope": SCOPE,
                "aud": token_uri,
                "iat": now,
                "exp": now + 3600,
            }
        ).encode("utf-8")
    )
    signing_input = f"{header}.{claims}".encode("ascii")

    private_key = serialization.load_pem_private_key(private_key_pem, password=None)
    signature = private_key.sign(signing_input, padding.PKCS1v15(), hashes.SHA256())
    assertion = f"{header}.{claims}.{_b64url(signature)}"

    body = urllib.parse.urlencode(
        {
            "grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer",
            "assertion": assertion,
        }
    ).encode("ascii")
    req = urllib.request.Request(
        token_uri,
        data=body,
        headers={"Content-Type": "application/x-www-form-urlencoded"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        data = json.loads(resp.read().decode("utf-8"))
    return data["access_token"]


def _api_request(
    method: str,
    url: str,
    token: str,
    body: bytes | None = None,
    content_type: str = "application/json",
    timeout: int = 60,
) -> dict:
    headers = {"Authorization": f"Bearer {token}"}
    if body is not None:
        headers["Content-Type"] = content_type
    req = urllib.request.Request(url, data=body, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read().decode("utf-8")
            return json.loads(raw) if raw.strip() else {}
    except urllib.error.HTTPError as exc:
        detail = exc.read().decode("utf-8", errors="replace")
        sys.exit(f"HTTP {exc.code} en {method} {url}:\n{detail}")


def _open_edit(token: str) -> str:
    data = _api_request("POST", f"{API_BASE}/edits", token, body=b"{}")
    return data["id"]


def _delete_edit(token: str, edit_id: str) -> None:
    try:
        _api_request("DELETE", f"{API_BASE}/edits/{edit_id}", token)
    except SystemExit:
        pass


def _cmd_check(token: str) -> None:
    edit_id = _open_edit(token)
    try:
        tracks_resp = _api_request("GET", f"{API_BASE}/edits/{edit_id}/tracks", token)
        tracks = tracks_resp.get("tracks", [])
        print(f"OK: conexión verificada con Google Play Console para {PACKAGE_NAME}.")
        if not tracks:
            print("Sin pistas con lanzamientos todavía.")
            return
        for track in tracks:
            track_name = track.get("track", "?")
            releases = track.get("releases", [])
            summary = []
            for rel in releases:
                codes = rel.get("versionCodes", [])
                status = rel.get("status", "?")
                name = rel.get("name", "")
                label = f"{name} " if name else ""
                summary.append(f"{label}codes={codes} ({status})")
            print(f"  - {track_name}: " + ("; ".join(summary) if summary else "sin versiones"))
    finally:
        _delete_edit(token, edit_id)


def _load_notes(notes_arg: str | None) -> str | None:
    if not notes_arg:
        return None
    if notes_arg.startswith("@"):
        return Path(notes_arg[1:]).read_text(encoding="utf-8").strip()
    return notes_arg.strip()


def _cmd_publish(args: argparse.Namespace, token: str) -> None:
    aab_path = Path(args.aab)
    if not aab_path.is_file():
        sys.exit(f"Error: no se encontró el AAB en: {aab_path}")

    notes = _load_notes(args.notes)
    if notes and len(notes) > 500:
        sys.exit(f"Error: las notas superan 500 caracteres ({len(notes)}).")

    edit_id = _open_edit(token)
    committed = False
    try:
        print(f"Subiendo AAB ({aab_path.stat().st_size / (1024 * 1024):.2f} MB)...")
        aab_bytes = aab_path.read_bytes()
        bundle_resp = _api_request(
            "POST",
            f"{UPLOAD_BASE}/edits/{edit_id}/bundles?uploadType=media",
            token,
            body=aab_bytes,
            content_type="application/octet-stream",
            timeout=300,
        )
        version_code = bundle_resp["versionCode"]
        print(f"AAB subido: versionCode={version_code}")

        release: dict = {
            "versionCodes": [str(version_code)],
            "status": args.status,
        }
        if args.release_name:
            release["name"] = args.release_name
        if notes:
            release["releaseNotes"] = [{"language": args.lang, "text": notes}]

        track_payload = json.dumps({"track": args.track, "releases": [release]}).encode("utf-8")
        _api_request(
            "PUT",
            f"{API_BASE}/edits/{edit_id}/tracks/{args.track}",
            token,
            body=track_payload,
        )

        if args.dry_run:
            _api_request("POST", f"{API_BASE}/edits/{edit_id}:validate", token, body=b"{}")
            print(
                f"DRY-RUN OK: versionCode={version_code} validado para pista "
                f"'{args.track}' (status={args.status}), sin publicar."
            )
            return

        _api_request("POST", f"{API_BASE}/edits/{edit_id}:commit", token, body=b"{}")
        committed = True
        print(
            f"PUBLICADO OK: versionCode={version_code} en pista '{args.track}' "
            f"(status={args.status})."
        )
    finally:
        if not committed:
            _delete_edit(token, edit_id)


def main() -> None:
    parser = argparse.ArgumentParser(description="Publicador de CuadraCasa en Google Play Console")
    parser.add_argument("--key", help="Ruta al JSON de la cuenta de servicio")
    parser.add_argument("--check", action="store_true", help="Verifica acceso y lista pistas")
    parser.add_argument("--aab", help="Ruta al archivo .aab firmado")
    parser.add_argument(
        "--track",
        default="alpha",
        help="Pista de destino (internal, alpha, beta, production o nombre de pista cerrada)",
    )
    parser.add_argument(
        "--status",
        choices=["completed", "draft"],
        default="completed",
        help="Estado del lanzamiento en la pista (default: completed)",
    )
    parser.add_argument("--release-name", help="Nombre visible del lanzamiento (ej: 2.1.0)")
    parser.add_argument("--notes", help="Notas de versión o @ruta_archivo (máx 500 caracteres)")
    parser.add_argument("--lang", default="es-419", help="Código de idioma (default: es-419)")
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Sube y valida el edit en Play Console sin hacer commit",
    )
    args = parser.parse_args()

    key_path = _resolve_key_path(args.key)
    token = _fetch_access_token(key_path)

    if args.check:
        _cmd_check(token)
        return

    if not args.aab:
        parser.error("Debes usar --check o indicar --aab <ruta>.")

    _cmd_publish(args, token)


if __name__ == "__main__":
    main()
