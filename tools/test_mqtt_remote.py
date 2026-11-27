"""CLI gratuita de diagnostico E2E para probar el televisor Google TV via MQTT TLS.

Permite enviar cualquier comando JSON al topico MQTT y observar en tiempo real
el estado retained del TV (panasonic/tv/status) y el ACK de ejecucion
(panasonic/tv/ack) antes o despues de configurar Alexa.
"""

from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import ssl
import sys
import threading
import time
from typing import Any, Dict, Optional
import uuid

import paho.mqtt.client as mqtt


def load_mqtt_properties(path: Path) -> Dict[str, str]:
    props: Dict[str, str] = {}
    if not path.exists():
        return props
    for raw_line in path.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        props[key.strip()] = value.strip()
    return props


def build_payload(
    action: str,
    step: Optional[int] = None,
    percent: Optional[int] = None,
    app: Optional[str] = None,
    query: Optional[str] = None,
) -> Dict[str, Any]:
    payload: Dict[str, Any] = {
        "action": action,
        "cmd_id": uuid.uuid4().hex[:12],
        "ts": int(time.time()),
    }
    if step is not None:
        payload["step"] = step
    if percent is not None:
        payload["percent"] = percent
    if app is not None:
        payload["app"] = app
    if query is not None:
        payload["query"] = query
    return payload


def resolve_connection_args(args: argparse.Namespace) -> Dict[str, Any]:
    default_props = Path(__file__).resolve().parents[1] / "android-tv-app" / "mqtt.properties"
    file_props = load_mqtt_properties(Path(args.config) if args.config else default_props)

    host = args.host or os.environ.get("MQTT_HOST") or file_props.get("MQTT_HOST", "")
    port = int(args.port or os.environ.get("MQTT_PORT") or file_props.get("MQTT_PORT", "8883"))
    user = args.user or os.environ.get("MQTT_USER") or file_props.get("MQTT_USER", "")
    password = args.password or os.environ.get("MQTT_PASS") or file_props.get("MQTT_PASS", "")
    prefix = (
        args.prefix
        or os.environ.get("MQTT_TOPIC_PREFIX")
        or file_props.get("MQTT_TOPIC_PREFIX", "panasonic/tv")
    ).strip().strip("/")

    return {
        "host": host.strip(),
        "port": port,
        "user": user.strip(),
        "password": password,
        "prefix": prefix or "panasonic/tv",
    }


def parse_args(argv: Optional[list[str]] = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Prueba de extremo a extremo del control remoto Panasonic Google TV via MQTT TLS."
    )
    parser.add_argument(
        "action",
        choices=[
            "status",
            "volume_up",
            "volume_down",
            "volume_set",
            "mute",
            "unmute",
            "power_off",
            "power_dialog",
            "media_play_pause",
            "media_play",
            "media_pause",
            "media_next",
            "media_previous",
            "media_fast_forward",
            "media_rewind",
            "go_home",
            "go_back",
            "open_recents",
            "open_app",
            "search_youtube",
        ],
        help="Accion a enviar al TV (o 'status' para consultar el estado retained).",
    )
    parser.add_argument("--step", type=int, help="Incremento/decremento de volumen (1-15).")
    parser.add_argument("--percent", type=int, help="Volumen objetivo en porcentaje (0-100).")
    parser.add_argument("--app", type=str, help="Nombre o alias de app para open_app (ej. youtube, netflix).")
    parser.add_argument("--query", type=str, help="Texto de busqueda para search_youtube.")
    parser.add_argument("--config", type=str, help="Ruta a mqtt.properties (por defecto android-tv-app/mqtt.properties).")
    parser.add_argument("--host", type=str, help="Host del broker MQTT TLS (ej. EMQX Cloud).")
    parser.add_argument("--port", type=int, help="Puerto TLS (8883).")
    parser.add_argument("--user", type=str, help="Usuario MQTT.")
    parser.add_argument("--password", type=str, help="Contrasena MQTT.")
    parser.add_argument("--prefix", type=str, help="Prefijo de topico (por defecto panasonic/tv).")
    parser.add_argument("--wait-ack", type=float, default=3.0, help="Segundos a esperar ACK/status del TV.")
    return parser.parse_args(argv)


def main(argv: Optional[list[str]] = None) -> int:
    args = parse_args(argv)
    cfg = resolve_connection_args(args)

    if not cfg["host"] or "TU_CLUSTER" in cfg["host"] or not cfg["user"] or not cfg["password"] or cfg["password"] == "TU_PASSWORD":
        print("Error: Faltan credenciales validas del broker MQTT. Configura android-tv-app/mqtt.properties o pasa --host/--user/--password.", file=sys.stderr)
        return 2

    command_topic = f"{cfg['prefix']}/command"
    status_topic = f"{cfg['prefix']}/status"
    ack_topic = f"{cfg['prefix']}/ack"

    connected = threading.Event()
    done_event = threading.Event()
    errors: list[str] = []
    expected_cmd_id: Optional[str] = None

    client = mqtt.Client(
        callback_api_version=mqtt.CallbackAPIVersion.VERSION2,
        client_id=f"pc-cli-{uuid.uuid4().hex[:8]}",
        protocol=mqtt.MQTTv311,
        clean_session=True,
    )
    client.username_pw_set(cfg["user"], cfg["password"])
    client.tls_set_context(ssl.create_default_context())

    def on_connect(c: mqtt.Client, _u: Any, _f: Any, reason_code: Any, _p: Any) -> None:
        if getattr(reason_code, "is_failure", False) or (isinstance(reason_code, int) and reason_code != 0):
            errors.append(f"Conexion rechazada por broker: {reason_code}")
            connected.set()
            return
        c.subscribe(status_topic, qos=0)
        c.subscribe(ack_topic, qos=0)
        connected.set()

    def on_message(_c: mqtt.Client, _u: Any, msg: Any) -> None:
        body = msg.payload.decode("utf-8", errors="replace")
        print(f"[RX {msg.topic}] {body}")
        if args.action == "status" and msg.topic == status_topic:
            done_event.set()
        elif expected_cmd_id and msg.topic == ack_topic:
            try:
                parsed = json.loads(body)
                if parsed.get("cmd_id") == expected_cmd_id:
                    done_event.set()
            except Exception:
                pass

    client.on_connect = on_connect
    client.on_message = on_message

    try:
        print(f"Conectando via TLS a {cfg['host']}:{cfg['port']} ...")
        client.connect(cfg["host"], cfg["port"], keepalive=20)
        client.loop_start()

        if not connected.wait(timeout=4.0):
            print("Error: Timeout conectando al broker MQTT.", file=sys.stderr)
            return 1
        if errors:
            print(f"Error: {errors[0]}", file=sys.stderr)
            return 1

        if args.action == "status":
            if not done_event.wait(timeout=args.wait_ack):
                print("No se recibio estado retained en el topico de status.")
                return 1
            return 0

        payload = build_payload(
            action=args.action,
            step=args.step,
            percent=args.percent,
            app=args.app,
            query=args.query,
        )
        expected_cmd_id = payload["cmd_id"]
        encoded = json.dumps(payload, ensure_ascii=False, separators=(",", ":"))
        print(f"[TX {command_topic}] {encoded}")
        info = client.publish(command_topic, encoded, qos=1, retain=False)
        info.wait_for_publish(timeout=3.0)
        if not info.is_published():
            print("Error: El broker no confirmo la publicacion (PUBACK).", file=sys.stderr)
            return 1

        if not done_event.wait(timeout=args.wait_ack):
            print("Comando publicado en el broker MQTT, pero no llego ACK del TV (verifica que el TV este encendido y conectado).")
        return 0
    finally:
        try:
            client.disconnect()
        except Exception:
            pass
        try:
            client.loop_stop()
        except Exception:
            pass


if __name__ == "__main__":
    raise SystemExit(main())
