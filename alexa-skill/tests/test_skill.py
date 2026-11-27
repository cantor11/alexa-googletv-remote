"""Suite de pruebas automatizadas para la Alexa-Hosted Skill y modelos JSON."""

from __future__ import annotations

import json
from pathlib import Path
import re
import sys
from typing import Any, Dict, Optional
from unittest.mock import MagicMock, patch

import pytest

ROOT_DIR = Path(__file__).resolve().parents[1]
LAMBDA_DIR = ROOT_DIR / "lambda"
if str(LAMBDA_DIR) not in sys.path:
    sys.path.insert(0, str(LAMBDA_DIR))

import config  # noqa: E402
import lambda_function  # noqa: E402
import mqtt_client  # noqa: E402


MODEL_FILES = [
    ROOT_DIR / "interactionModel.json",
    ROOT_DIR / "models" / "es-US.json",
    ROOT_DIR / "models" / "en-US.json",
    ROOT_DIR / "models" / "es-MX.json",
    ROOT_DIR / "models" / "es-ES.json",
]

FORBIDDEN_PUNCTUATION = re.compile(r"[¿?¡!.,;:+@#$%^&*()=]")
DIGIT_PATTERN = re.compile(r"\d")
SLOT_REF_PATTERN = re.compile(r"\{([A-Za-z0-9_]+)\}")


def _build_alexa_event(
    request_type: str = "IntentRequest",
    intent_name: Optional[str] = None,
    slots: Optional[Dict[str, Any]] = None,
    locale: str = "es-US",
    session_attributes: Optional[Dict[str, Any]] = None,
) -> Dict[str, Any]:
    request: Dict[str, Any] = {
        "type": request_type,
        "requestId": "amzn1.echo-api.request.test-1",
        "timestamp": "2026-11-19T20:00:00Z",
        "locale": locale,
    }
    if request_type == "IntentRequest":
        request["intent"] = {
            "name": intent_name,
            "confirmationStatus": "NONE",
            "slots": slots or {},
        }
    elif request_type == "SessionEndedRequest":
        request["reason"] = "USER_INITIATED"

    return {
        "version": "1.0",
        "session": {
            "new": not bool(session_attributes),
            "sessionId": "amzn1.echo-api.session.test-1",
            "application": {"applicationId": "amzn1.ask.skill.test-1"},
            "attributes": session_attributes or {},
            "user": {"userId": "amzn1.ask.account.test-1"},
        },
        "context": {
            "System": {
                "application": {"applicationId": "amzn1.ask.skill.test-1"},
                "user": {"userId": "amzn1.ask.account.test-1"},
                "device": {"deviceId": "amzn1.ask.device.test-1", "supportedInterfaces": {}},
            }
        },
        "request": request,
    }


def _extract_ssml(response: Dict[str, Any]) -> str:
    return response["response"]["outputSpeech"]["ssml"]


@pytest.mark.parametrize("model_path", MODEL_FILES, ids=lambda p: p.name)
def test_interaction_models_follow_alexa_rules(model_path: Path) -> None:
    assert model_path.exists(), f"Missing model file: {model_path}"
    raw_bytes = model_path.read_bytes()
    assert not raw_bytes.startswith(b"\xef\xbb\xbf"), "Model must be UTF-8 without BOM"

    data = json.loads(raw_bytes.decode("utf-8"))
    lm = data["interactionModel"]["languageModel"]

    invocation = lm["invocationName"]
    assert invocation == invocation.lower()
    assert len(invocation.split()) >= 2
    assert not FORBIDDEN_PUNCTUATION.search(invocation)
    assert not DIGIT_PATTERN.search(invocation)

    declared_types = {t["name"]: t for t in lm.get("types", [])}
    seen_utterances: Dict[str, str] = {}
    intent_names = set()

    for intent in lm["intents"]:
        name = intent["name"]
        intent_names.add(name)
        slots = {s["name"]: s["type"] for s in intent.get("slots", [])}

        for slot_name, slot_type in slots.items():
            if not slot_type.startswith("AMAZON."):
                assert slot_type in declared_types, f"Unknown slot type {slot_type}"

        search_slots = [k for k, v in slots.items() if v == "AMAZON.SearchQuery"]
        assert len(search_slots) <= 1

        for sample in intent.get("samples", []):
            assert not FORBIDDEN_PUNCTUATION.search(sample), (
                f"Forbidden punctuation in {model_path.name}/{name}: {sample}"
            )
            assert not DIGIT_PATTERN.search(sample), (
                f"Bare digit in {model_path.name}/{name}: {sample}"
            )
            normalized = sample.strip().lower()
            assert normalized not in seen_utterances, (
                f"Duplicate utterance '{sample}' in {name} and {seen_utterances[normalized]}"
            )
            seen_utterances[normalized] = name

            referenced_slots = SLOT_REF_PATTERN.findall(sample)
            for ref in referenced_slots:
                assert ref in slots, f"Undeclared slot '{ref}' in {name}: {sample}"

            if search_slots:
                assert len(referenced_slots) == 1 and referenced_slots[0] == search_slots[0]
                stripped = SLOT_REF_PATTERN.sub("", sample).strip()
                assert len(stripped) > 0, (
                    f"AMAZON.SearchQuery utterance missing carrier phrase: {sample}"
                )

    for required_builtin in (
        "AMAZON.CancelIntent",
        "AMAZON.HelpIntent",
        "AMAZON.StopIntent",
        "AMAZON.FallbackIntent",
    ):
        assert required_builtin in intent_names

    # Verify custom slot types have no forbidden punctuation or duplicate values
    for type_name, type_def in declared_types.items():
        seen_vals = set()
        for entry in type_def["values"]:
            candidates = [entry["name"]["value"]] + entry["name"].get("synonyms", [])
            for val in candidates:
                assert not FORBIDDEN_PUNCTUATION.search(val), (
                    f"Forbidden punctuation in slot type {type_name}: {val}"
                )
                norm = val.strip().lower()
                assert norm not in seen_vals, f"Duplicate slot value '{val}' in {type_name}"
                seen_vals.add(norm)


def test_all_model_intents_have_registered_handlers() -> None:
    model = json.loads((ROOT_DIR / "interactionModel.json").read_text(encoding="utf-8"))
    intent_names = [i["name"] for i in model["interactionModel"]["languageModel"]["intents"]]

    with patch.object(lambda_function, "publish_command", return_value={"cmd_id": "test"}), patch.object(
        lambda_function, "fetch_tv_status", return_value={"online": True, "volumePercent": 40, "muted": False}
    ):
        for intent_name in intent_names:
            event = _build_alexa_event(intent_name=intent_name, locale="es-US")
            resp = lambda_function.lambda_handler(event, None)
            ssml = _extract_ssml(resp)
            assert "Ocurrió un error" not in ssml, f"Intent {intent_name} fell into error handler"


@pytest.mark.parametrize(
    "locale,expected_fragment",
    [
        ("es-US", "Control tele listo"),
        ("es-MX", "Control tele listo"),
        ("es-ES", "Control tele listo"),
        ("en-US", "TV remote ready"),
    ],
)
def test_launch_request_bilingual_and_keeps_session(locale: str, expected_fragment: str) -> None:
    event = _build_alexa_event(request_type="LaunchRequest", locale=locale)
    resp = lambda_function.lambda_handler(event, None)
    assert expected_fragment in _extract_ssml(resp)
    assert resp["response"]["shouldEndSession"] is False
    assert resp["sessionAttributes"]["keep_session"] is True


def test_volume_up_default_and_clamped_step() -> None:
    with patch.object(lambda_function, "publish_command") as mock_pub:
        # One-shot without slot -> default step 3, closes session
        resp = lambda_function.lambda_handler(
            _build_alexa_event(intent_name="SubirVolumenIntent", locale="es-US"),
            None,
        )
        mock_pub.assert_called_once_with("volume_up", step=3)
        assert resp["response"]["shouldEndSession"] is True

        mock_pub.reset_mock()
        # Continuous session with excessive slot 99 -> clamped to 15, keeps session
        resp2 = lambda_function.lambda_handler(
            _build_alexa_event(
                intent_name="SubirVolumenIntent",
                slots={"cantidad": {"name": "cantidad", "value": "99"}},
                locale="en-US",
                session_attributes={"keep_session": True},
            ),
            None,
        )
        mock_pub.assert_called_once_with("volume_up", step=15)
        assert "15" in _extract_ssml(resp2)
        assert resp2["response"]["shouldEndSession"] is False


def test_volume_set_and_missing_slot() -> None:
    with patch.object(lambda_function, "publish_command") as mock_pub:
        resp_missing = lambda_function.lambda_handler(
            _build_alexa_event(intent_name="FijarVolumenIntent", locale="es-US"),
            None,
        )
        mock_pub.assert_not_called()
        assert resp_missing["response"]["shouldEndSession"] is False

        resp_ok = lambda_function.lambda_handler(
            _build_alexa_event(
                intent_name="FijarVolumenIntent",
                slots={"nivel": {"name": "nivel", "value": "45"}},
                locale="en-US",
            ),
            None,
        )
        mock_pub.assert_called_once_with("volume_set", percent=45)
        assert "45 percent" in _extract_ssml(resp_ok)


def test_open_app_uses_entity_resolution_and_bilingual_settings() -> None:
    resolved_slot = {
        "app": {
            "name": "app",
            "value": "hbo",
            "resolutions": {
                "resolutionsPerAuthority": [
                    {
                        "authority": "amzn1.er-authority.echo-sdk.test.TVAppName",
                        "status": {"code": "ER_SUCCESS_MATCH"},
                        "values": [{"value": {"name": "Max", "id": "max"}}],
                    }
                ]
            },
        }
    }
    with patch.object(lambda_function, "publish_command") as mock_pub:
        resp = lambda_function.lambda_handler(
            _build_alexa_event(intent_name="AbrirAppIntent", slots=resolved_slot, locale="es-US"),
            None,
        )
        mock_pub.assert_called_once_with("open_app", app="max")
        assert "Abriendo Max" in _extract_ssml(resp)


def test_search_youtube_intent() -> None:
    with patch.object(lambda_function, "publish_command") as mock_pub:
        resp = lambda_function.lambda_handler(
            _build_alexa_event(
                intent_name="BuscarYouTubeIntent",
                slots={"consulta": {"name": "consulta", "value": "lo fi hip hop"}},
                locale="en-US",
            ),
            None,
        )
        mock_pub.assert_called_once_with("search_youtube", query="lo fi hip hop")
        assert "lo fi hip hop" in _extract_ssml(resp)


def test_power_off_always_ends_session() -> None:
    with patch.object(lambda_function, "publish_command") as mock_pub:
        resp = lambda_function.lambda_handler(
            _build_alexa_event(
                intent_name="ApagarTeleIntent",
                locale="es-US",
                session_attributes={"keep_session": True},
            ),
            None,
        )
        mock_pub.assert_called_once_with("power_off")
        assert resp["response"]["shouldEndSession"] is True


def test_status_intent_online_offline_and_unknown() -> None:
    with patch.object(
        lambda_function,
        "fetch_tv_status",
        return_value={"online": True, "volumePercent": 28, "muted": True},
    ):
        resp = lambda_function.lambda_handler(
            _build_alexa_event(intent_name="ConsultarEstadoIntent", locale="es-US"),
            None,
        )
        ssml = _extract_ssml(resp)
        assert "28 por ciento" in ssml and "silencio" in ssml

    with patch.object(lambda_function, "fetch_tv_status", return_value={"online": False}):
        resp_off = lambda_function.lambda_handler(
            _build_alexa_event(intent_name="ConsultarEstadoIntent", locale="en-US"),
            None,
        )
        assert "off or disconnected" in _extract_ssml(resp_off)

    with patch.object(lambda_function, "fetch_tv_status", return_value=None):
        resp_none = lambda_function.lambda_handler(
            _build_alexa_event(intent_name="ConsultarEstadoIntent", locale="en-US"),
            None,
        )
        assert "No status has been reported" in _extract_ssml(resp_none)


def test_mqtt_client_publish_uses_tls_v2_and_qos1() -> None:
    settings = config.MqttSettings(
        host="cluster.ala.us-east-1.emqxsl.com",
        port=8883,
        username="tv_alexa",
        password="secret-password",
        command_topic="panasonic/tv/command",
        status_topic="panasonic/tv/status",
    )

    fake_client = MagicMock()
    fake_info = MagicMock()
    fake_info.is_published.return_value = True
    fake_client.publish.return_value = fake_info

    def simulate_loop_start() -> None:
        if fake_client.on_connect:
            fake_client.on_connect(fake_client, None, None, 0, None)

    fake_client.loop_start.side_effect = simulate_loop_start

    with patch("mqtt_client.mqtt.Client", return_value=fake_client) as mock_cls:
        payload = mqtt_client.publish_command("volume_up", settings=settings, step=4)

    _, kwargs = mock_cls.call_args
    assert kwargs["callback_api_version"] == mqtt_client.mqtt.CallbackAPIVersion.VERSION2
    fake_client.username_pw_set.assert_called_once_with("tv_alexa", "secret-password")
    fake_client.tls_set_context.assert_called_once()
    fake_client.connect.assert_called_once_with("cluster.ala.us-east-1.emqxsl.com", 8883, keepalive=15)

    pub_args, pub_kwargs = fake_client.publish.call_args
    assert pub_args[0] == "panasonic/tv/command"
    decoded = json.loads(pub_args[1])
    assert decoded["action"] == "volume_up"
    assert decoded["step"] == 4
    assert decoded["cmd_id"] == payload["cmd_id"]
    assert pub_kwargs["qos"] == 1
    assert pub_kwargs["retain"] is False
    fake_info.wait_for_publish.assert_called_once()
    fake_client.disconnect.assert_called_once()
    fake_client.loop_stop.assert_called_once()


def test_mqtt_client_rejects_unconfigured_placeholders() -> None:
    unconfigured = config.MqttSettings(
        host="TU_CLUSTER.ala.us-east-1.emqxsl.com",
        port=8883,
        username="tv_alexa",
        password="TU_PASSWORD",
        command_topic="panasonic/tv/command",
        status_topic="panasonic/tv/status",
    )
    with pytest.raises(mqtt_client.MqttConfigError):
        mqtt_client.publish_command("mute", settings=unconfigured)
