"""Pruebas unitarias para tools/test_mqtt_remote.py."""

from __future__ import annotations

from pathlib import Path
import sys

TOOLS_DIR = Path(__file__).resolve().parents[1]
if str(TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_DIR))

import test_mqtt_remote as cli  # noqa: E402


def test_load_mqtt_properties_parses_comments_and_values(tmp_path: Path) -> None:
    props_file = tmp_path / "mqtt.properties"
    props_file.write_text(
        "# comment\n"
        "MQTT_HOST=abc.ala.us-east-1.emqxsl.com\n"
        "MQTT_PORT=8883\n"
        "MQTT_USER=tv_alexa\n"
        "MQTT_PASS=pass=with=equals\n"
        "MQTT_TOPIC_PREFIX=/panasonic/tv/\n",
        encoding="utf-8",
    )
    loaded = cli.load_mqtt_properties(props_file)
    assert loaded["MQTT_HOST"] == "abc.ala.us-east-1.emqxsl.com"
    assert loaded["MQTT_PASS"] == "pass=with=equals"

    args = cli.parse_args(["volume_up", "--step", "5", "--config", str(props_file)])
    cfg = cli.resolve_connection_args(args)
    assert cfg["host"] == "abc.ala.us-east-1.emqxsl.com"
    assert cfg["port"] == 8883
    assert cfg["prefix"] == "panasonic/tv"


def test_build_payload_omits_none_fields() -> None:
    payload = cli.build_payload("open_app", app="youtube")
    assert payload["action"] == "open_app"
    assert payload["app"] == "youtube"
    assert "step" not in payload
    assert "percent" not in payload
    assert isinstance(payload["cmd_id"], str) and len(payload["cmd_id"]) == 12
    assert isinstance(payload["ts"], int)
