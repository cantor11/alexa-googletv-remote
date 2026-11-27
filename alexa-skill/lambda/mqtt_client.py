"""Cliente MQTT TLS (Paho v2) optimizado para AWS Lambda / Alexa-Hosted."""

from __future__ import annotations

import json
import logging
import ssl
import threading
import time
import uuid
from typing import Any, Dict, List, Optional

import paho.mqtt.client as mqtt

from config import MqttSettings, load_settings

logger = logging.getLogger(__name__)


class MqttConfigError(RuntimeError):
    """Error lanzado cuando faltan credenciales MQTT validas."""


class MqttBrokerError(RuntimeError):
    """Error lanzado ante fallo de conexion, autenticacion o timeout MQTT."""


def build_command_payload(action: str, **params: Any) -> Dict[str, Any]:
    payload: Dict[str, Any] = {
        "action": action,
        "cmd_id": uuid.uuid4().hex[:12],
        "ts": int(time.time()),
    }
    for key, value in params.items():
        if value is not None:
            payload[key] = value
    return payload


def _create_tls_client(settings: MqttSettings, client_prefix: str) -> mqtt.Client:
    client_id = f"{client_prefix}-{uuid.uuid4().hex[:8]}"
    client = mqtt.Client(
        callback_api_version=mqtt.CallbackAPIVersion.VERSION2,
        client_id=client_id,
        protocol=mqtt.MQTTv311,
        clean_session=True,
    )
    client.username_pw_set(settings.username, settings.password)
    ssl_context = ssl.create_default_context()
    client.tls_set_context(ssl_context)
    return client


def publish_command(
    action: str,
    settings: Optional[MqttSettings] = None,
    **params: Any,
) -> Dict[str, Any]:
    """Publica un comando JSON en el broker MQTT TLS con QoS 1 y timeout corto (<3s)."""
    cfg = settings or load_settings()
    if not cfg.is_configured():
        raise MqttConfigError("MQTT settings still contain placeholder values.")

    payload = build_command_payload(action, **params)
    payload_str = json.dumps(payload, ensure_ascii=False, separators=(",", ":"))

    connected = threading.Event()
    connect_error: List[str] = []

    client = _create_tls_client(cfg, "alexa-cmd")

    def on_connect(
        _client: mqtt.Client,
        _userdata: Any,
        _flags: Any,
        reason_code: Any,
        _properties: Any,
    ) -> None:
        if getattr(reason_code, "is_failure", False) or (
            isinstance(reason_code, int) and reason_code != 0
        ):
            connect_error.append(f"Broker rejected connection: {reason_code}")
        connected.set()

    client.on_connect = on_connect

    try:
        client.connect(cfg.host, cfg.port, keepalive=15)
        client.loop_start()

        if not connected.wait(timeout=cfg.connect_timeout_s):
            raise MqttBrokerError("Timeout connecting to MQTT broker.")
        if connect_error:
            raise MqttBrokerError(connect_error[0])

        info = client.publish(cfg.command_topic, payload_str, qos=1, retain=False)
        info.wait_for_publish(timeout=cfg.publish_timeout_s)
        if not info.is_published():
            raise MqttBrokerError("Timeout waiting for MQTT PUBACK.")

        logger.info("Published action=%s cmd_id=%s", action, payload["cmd_id"])
        return payload
    except MqttBrokerError:
        raise
    except Exception as exc:
        logger.exception("Failed publishing MQTT command action=%s", action)
        raise MqttBrokerError(str(exc)) from exc
    finally:
        try:
            client.disconnect()
        except Exception:
            pass
        try:
            client.loop_stop()
        except Exception:
            pass


def fetch_tv_status(settings: Optional[MqttSettings] = None) -> Optional[Dict[str, Any]]:
    """Lee el mensaje retained del topico de estado del TV con timeout corto."""
    cfg = settings or load_settings()
    if not cfg.is_configured():
        raise MqttConfigError("MQTT settings still contain placeholder values.")

    connected = threading.Event()
    received = threading.Event()
    connect_error: List[str] = []
    result: List[Dict[str, Any]] = []

    client = _create_tls_client(cfg, "alexa-stat")

    def on_connect(
        c: mqtt.Client,
        _userdata: Any,
        _flags: Any,
        reason_code: Any,
        _properties: Any,
    ) -> None:
        if getattr(reason_code, "is_failure", False) or (
            isinstance(reason_code, int) and reason_code != 0
        ):
            connect_error.append(f"Broker rejected connection: {reason_code}")
            connected.set()
            return
        c.subscribe(cfg.status_topic, qos=0)
        connected.set()

    def on_message(_client: mqtt.Client, _userdata: Any, msg: Any) -> None:
        try:
            decoded = msg.payload.decode("utf-8")
            parsed = json.loads(decoded)
            if isinstance(parsed, dict):
                result.append(parsed)
                received.set()
        except Exception:
            logger.warning("Invalid JSON payload on status topic")

    client.on_connect = on_connect
    client.on_message = on_message

    try:
        client.connect(cfg.host, cfg.port, keepalive=15)
        client.loop_start()

        if not connected.wait(timeout=cfg.connect_timeout_s):
            raise MqttBrokerError("Timeout connecting to MQTT broker.")
        if connect_error:
            raise MqttBrokerError(connect_error[0])

        received.wait(timeout=cfg.status_timeout_s)
        return result[0] if result else None
    except MqttBrokerError:
        raise
    except Exception as exc:
        logger.exception("Failed reading TV status")
        raise MqttBrokerError(str(exc)) from exc
    finally:
        try:
            client.disconnect()
        except Exception:
            pass
        try:
            client.loop_stop()
        except Exception:
            pass
